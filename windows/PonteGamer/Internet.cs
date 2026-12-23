using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.RegularExpressions;
using System.Xml.Linq;

namespace PonteGamer;

/// <summary>Descobre como o PC é alcançado de fora: IP público, IPv6, UPnP e CGNAT.</summary>
public class Internet
{
    public string Ipv4Publico;        // como a internet vê a casa
    public string IpExternoRoteador;  // o que o roteador diz ter na WAN (UPnP)
    public string Ipv6;
    public string Upnp = "não testado";
    public bool PortaMapeada;
    public string Cgnat = "desconhecido"; // sim / não / desconhecido
    public string Dica = "";
    public DateTime Quando;

    static readonly HttpClient http = new() { Timeout = TimeSpan.FromSeconds(6) };

    public static async Task<Internet> Descobrir(Config cfg, string lanIp, bool mapear)
    {
        var r = new Internet { Quando = DateTime.Now, Ipv6 = RedeWindows.Ipv6Global() };
        try
        {
            // Serviço público só para saber o IPv4 da casa; nada do usuário é enviado.
            var s = (await http.GetStringAsync("https://api.ipify.org")).Trim();
            if (IPAddress.TryParse(s, out var a) && a.AddressFamily == AddressFamily.InterNetwork) r.Ipv4Publico = s;
        }
        catch { }

        try
        {
            var igd = await Igd.Achar();
            if (igd == null) r.Upnp = "roteador sem UPnP (ou desligado)";
            else
            {
                r.IpExternoRoteador = await igd.IpExterno();
                if (mapear && lanIp != null)
                {
                    await igd.MapearUdp(cfg.Porta, lanIp, "Ponte Gamer (WireGuard)");
                    r.PortaMapeada = true;
                    r.Upnp = $"porta UDP {cfg.Porta} aberta por UPnP";
                }
                else r.Upnp = "UPnP disponível";
            }
        }
        catch (Exception e) { r.Upnp = "UPnP falhou: " + e.Message; }

        if (r.IpExternoRoteador != null && IPAddress.TryParse(r.IpExternoRoteador, out var ext))
        {
            if (RedeWindows.EhCgnat(ext) || RedeWindows.EhPrivado(ext)) r.Cgnat = "sim";
            else if (r.Ipv4Publico != null) r.Cgnat = r.Ipv4Publico == r.IpExternoRoteador ? "não" : "sim";
        }

        if (r.Cgnat == "sim")
            r.Dica = r.Ipv6 != null
                ? "O IPv4 da sua internet é compartilhado (CGNAT ou roteador atrás de outro). Pelo IPv4 a conexão direta não chega. Use o IPv6 (precisa liberar UDP " + cfg.Porta + " no firewall IPv6 do roteador) ou peça IP público à operadora. Sem isso, só com retransmissor."
                : "O IPv4 da sua internet é compartilhado (CGNAT ou roteador atrás de outro) e o PC não tem IPv6. A conexão direta não chega: peça IP público à operadora, ative o IPv6 no roteador ou use um retransmissor.";
        else if (r.Cgnat == "não" && !r.PortaMapeada)
            r.Dica = $"IP público direto. Abra a porta UDP {cfg.Porta} para {lanIp} no roteador (ou clique em \"Abrir porta por UPnP\").";
        else if (r.PortaMapeada)
            r.Dica = "Pronto para conexão direta pelo 4G.";
        return r;
    }
}

/// <summary>Cliente UPnP IGD mínimo (SSDP + SOAP) para abrir só a porta UDP do túnel.</summary>
public class Igd
{
    string controlUrl, servico;

    public static async Task<Igd> Achar()
    {
        using var udp = new UdpClient(AddressFamily.InterNetwork);
        udp.Client.ReceiveTimeout = 2500;
        foreach (var st in new[] { "urn:schemas-upnp-org:device:InternetGatewayDevice:1", "urn:schemas-upnp-org:device:InternetGatewayDevice:2" })
        {
            var msg = Encoding.ASCII.GetBytes($"M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: {st}\r\n\r\n");
            await udp.SendAsync(msg, msg.Length, new IPEndPoint(IPAddress.Parse("239.255.255.250"), 1900));
        }
        var fim = DateTime.UtcNow.AddSeconds(3);
        while (DateTime.UtcNow < fim)
        {
            var t = udp.ReceiveAsync();
            if (await Task.WhenAny(t, Task.Delay(fim - DateTime.UtcNow)) != t) break;
            var txt = Encoding.ASCII.GetString(t.Result.Buffer);
            var m = Regex.Match(txt, @"(?im)^location:\s*(\S+)");
            if (!m.Success) continue;
            try
            {
                var igd = await Ler(m.Groups[1].Value);
                if (igd != null) return igd;
            }
            catch { }
        }
        return null;
    }

    static async Task<Igd> Ler(string url)
    {
        using var http = new HttpClient { Timeout = TimeSpan.FromSeconds(4) };
        var xml = XDocument.Parse(await http.GetStringAsync(url));
        foreach (var s in xml.Descendants().Where(e => e.Name.LocalName == "service"))
        {
            string tipo = s.Elements().FirstOrDefault(e => e.Name.LocalName == "serviceType")?.Value ?? "";
            if (!tipo.Contains("WANIPConnection") && !tipo.Contains("WANPPPConnection")) continue;
            string ctl = s.Elements().FirstOrDefault(e => e.Name.LocalName == "controlURL")?.Value;
            if (ctl == null) continue;
            return new Igd { controlUrl = new Uri(new Uri(url), ctl).ToString(), servico = tipo };
        }
        return null;
    }

    async Task<string> Soap(string acao, string args)
    {
        using var http = new HttpClient { Timeout = TimeSpan.FromSeconds(5) };
        var corpo = $"<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:{acao} xmlns:u=\"{servico}\">{args}</u:{acao}></s:Body></s:Envelope>";
        var req = new HttpRequestMessage(HttpMethod.Post, controlUrl) { Content = new StringContent(corpo, Encoding.UTF8, "text/xml") };
        req.Headers.Add("SOAPAction", $"\"{servico}#{acao}\"");
        var resp = await http.SendAsync(req);
        var txt = await resp.Content.ReadAsStringAsync();
        if (!resp.IsSuccessStatusCode)
        {
            var e = Regex.Match(txt, "<errorDescription>(.*?)</errorDescription>");
            throw new Exception(e.Success ? e.Groups[1].Value : $"HTTP {(int)resp.StatusCode}");
        }
        return txt;
    }

    public async Task<string> IpExterno()
    {
        var x = await Soap("GetExternalIPAddress", "");
        var m = Regex.Match(x, "<NewExternalIPAddress>(.*?)</NewExternalIPAddress>");
        return m.Success ? m.Groups[1].Value : null;
    }

    public Task MapearUdp(int porta, string ipInterno, string desc) => Soap("AddPortMapping",
        $"<NewRemoteHost></NewRemoteHost><NewExternalPort>{porta}</NewExternalPort><NewProtocol>UDP</NewProtocol>" +
        $"<NewInternalPort>{porta}</NewInternalPort><NewInternalClient>{ipInterno}</NewInternalClient><NewEnabled>1</NewEnabled>" +
        $"<NewPortMappingDescription>{desc}</NewPortMappingDescription><NewLeaseDuration>0</NewLeaseDuration>");
}
