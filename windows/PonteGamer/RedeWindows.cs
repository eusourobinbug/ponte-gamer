using System.Diagnostics;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Text;

namespace PonteGamer;

/// <summary>Ajustes de rede do Windows feitos só no adaptador da própria ponte.</summary>
static class RedeWindows
{
    public const string RegraUdp = "Ponte Gamer - WireGuard (UDP)";
    public const string RegraPrograma = "Ponte Gamer - servicos do tunel";

    public static (int codigo, string saida) Rodar(string exe, string args)
    {
        var psi = new ProcessStartInfo(exe, args)
        {
            UseShellExecute = false, CreateNoWindow = true,
            RedirectStandardOutput = true, RedirectStandardError = true,
            StandardOutputEncoding = Encoding.UTF8
        };
        using var p = Process.Start(psi);
        string o = p.StandardOutput.ReadToEnd() + p.StandardError.ReadToEnd();
        p.WaitForExit(15000);
        return (p.ExitCode, o.Trim());
    }

    /// <summary>
    /// Endereço do PC no túnel + MTU + "weak host" só no adaptador PonteGamer.
    /// O weak host é o que permite ao celular falar com o IP local do PC (ex.: 192.168.0.10)
    /// pela rota do túnel: o Windows aceita, nessa interface, pacotes para os outros IPs do PC e
    /// responde por ela. Encaminhamento (roteamento para outros aparelhos da casa) fica desligado.
    /// </summary>
    public static void ConfigurarAdaptador(uint indice, string ipPc, int mtu)
    {
        string i = indice.ToString();
        Exigir(Rodar("netsh", $"interface ipv4 set address name={i} source=static address={ipPc} mask=255.255.255.0 gateway=none"));
        Exigir(Rodar("netsh", $"interface ipv4 set subinterface {i} mtu={mtu} store=active"));
        Exigir(Rodar("netsh", $"interface ipv4 set interface {i} weakhostreceive=enabled weakhostsend=enabled forwarding=disabled store=active"));
        // Sem IPv6 no túnel (o celular usa só IPv4 aqui) e sem registrar o adaptador no DNS.
        Rodar("netsh", $"interface ipv6 set interface {i} routerdiscovery=disabled store=active");
    }

    static void Exigir((int codigo, string saida) r)
    {
        if (r.codigo != 0) throw new Exception("netsh: " + r.saida);
    }

    public static void LiberarFirewall(int portaUdp, string exe)
    {
        Rodar("netsh", $"advfirewall firewall delete rule name=\"{RegraUdp}\"");
        Rodar("netsh", $"advfirewall firewall add rule name=\"{RegraUdp}\" dir=in action=allow protocol=UDP localport={portaUdp} profile=any");
        Rodar("netsh", $"advfirewall firewall delete rule name=\"{RegraPrograma}\"");
        Rodar("netsh", $"advfirewall firewall add rule name=\"{RegraPrograma}\" dir=in action=allow program=\"{exe}\" profile=any");
    }

    public static bool AguardarIp(string ip, int ms)
    {
        var alvo = IPAddress.Parse(ip);
        var sw = Stopwatch.StartNew();
        while (sw.ElapsedMilliseconds < ms)
        {
            foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
                foreach (var u in ni.GetIPProperties().UnicastAddresses)
                    if (u.Address.Equals(alvo) && u.DuplicateAddressDetectionState == DuplicateAddressDetectionState.Preferred) return true;
            Thread.Sleep(200);
        }
        return false;
    }

    public record IpLocal(string Ip, string Interface, bool Cabo);

    /// <summary>IPs IPv4 do PC nas redes de casa (interfaces com gateway), cabo primeiro.</summary>
    public static List<IpLocal> IpsLan()
    {
        var lista = new List<IpLocal>();
        foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
        {
            if (ni.OperationalStatus != OperationalStatus.Up || ni.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
            if (ni.Name == Ponte.NomeAdaptador || ni.Description.Contains("WireGuard", StringComparison.OrdinalIgnoreCase)) continue;
            var props = ni.GetIPProperties();
            if (!props.GatewayAddresses.Any(g => g.Address.AddressFamily == AddressFamily.InterNetwork && !g.Address.Equals(IPAddress.Any))) continue;
            foreach (var u in props.UnicastAddresses)
                if (u.Address.AddressFamily == AddressFamily.InterNetwork)
                    lista.Add(new IpLocal(u.Address.ToString(), ni.Name, ni.NetworkInterfaceType == NetworkInterfaceType.Ethernet));
        }
        return lista.OrderByDescending(x => x.Cabo).ToList();
    }

    /// <summary>IPv6 global e estável (não temporário) do PC, se houver.</summary>
    public static string Ipv6Global()
    {
        foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
        {
            if (ni.OperationalStatus != OperationalStatus.Up || ni.Name == Ponte.NomeAdaptador) continue;
            foreach (var u in ni.GetIPProperties().UnicastAddresses)
            {
                var a = u.Address;
                if (a.AddressFamily != AddressFamily.InterNetworkV6 || a.IsIPv6LinkLocal || a.IsIPv6SiteLocal || a.IsIPv6Teredo) continue;
                byte b0 = a.GetAddressBytes()[0];
                if ((b0 & 0xE0) != 0x20) continue; // só 2000::/3 (global)
                if (u.SuffixOrigin == SuffixOrigin.Random) continue; // temporário muda sozinho
                return a.ToString();
            }
        }
        return null;
    }

    /// <summary>Escolhe uma /24 para o túnel que não colida com as redes do PC.</summary>
    public static string RedeLivre(string preferida)
    {
        var usadas = new HashSet<string>();
        foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
        {
            if (ni.Name == Ponte.NomeAdaptador) continue;
            foreach (var u in ni.GetIPProperties().UnicastAddresses)
                if (u.Address.AddressFamily == AddressFamily.InterNetwork)
                {
                    var b = u.Address.GetAddressBytes();
                    usadas.Add($"{b[0]}.{b[1]}.{b[2]}");
                }
        }
        if (!usadas.Contains(preferida)) return preferida;
        for (int x = 77; x < 120; x++) if (!usadas.Contains($"10.{x}.0")) return $"10.{x}.0";
        return preferida;
    }

    public static bool TcpOuvindo(int porta) =>
        IPGlobalProperties.GetIPGlobalProperties().GetActiveTcpListeners().Any(e => e.Port == porta);

    public static bool EhPrivado(IPAddress a)
    {
        if (IPAddress.IsLoopback(a)) return true;
        if (a.IsIPv4MappedToIPv6) a = a.MapToIPv4();
        if (a.AddressFamily == AddressFamily.InterNetworkV6) return a.IsIPv6LinkLocal || a.IsIPv6UniqueLocal;
        var b = a.GetAddressBytes();
        return b[0] == 10 || (b[0] == 172 && b[1] >= 16 && b[1] < 32) || (b[0] == 192 && b[1] == 168) || (b[0] == 169 && b[1] == 254);
    }

    /// <summary>100.64.0.0/10: faixa usada pelas operadoras no CGNAT.</summary>
    public static bool EhCgnat(IPAddress a)
    {
        var b = a.GetAddressBytes();
        return a.AddressFamily == AddressFamily.InterNetwork && b[0] == 100 && b[1] >= 64 && b[1] < 128;
    }

    public static bool NaRede(IPAddress a, string rede24)
    {
        if (a.IsIPv4MappedToIPv6) a = a.MapToIPv4();
        if (a.AddressFamily != AddressFamily.InterNetwork) return false;
        var b = a.GetAddressBytes();
        return $"{b[0]}.{b[1]}.{b[2]}" == rede24;
    }
}
