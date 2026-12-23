using System.Net;
using System.Net.Sockets;
using System.Text.Json.Nodes;

namespace PonteGamer;

static class Log
{
    static readonly object trava = new();
    public static readonly List<string> Recentes = new();
    public static void Info(string m)
    {
        var linha = $"{DateTime.Now:HH:mm:ss} {m}";
        lock (trava)
        {
            Recentes.Add(linha);
            if (Recentes.Count > 200) Recentes.RemoveAt(0);
            try { Directory.CreateDirectory(Config.Pasta); File.AppendAllText(Path.Combine(Config.Pasta, "ponte.log"), linha + Environment.NewLine); } catch { }
        }
    }
}

/// <summary>Coração do componente Windows: túnel WireGuard + serviços + estado para o painel.</summary>
public class Ponte
{
    public const string NomeAdaptador = "PonteGamer";
    public Config Cfg { get; private set; }
    public AdaptadorWg Adaptador { get; private set; }
    public Pareamento Pareamento { get; private set; }
    public Sonda Sonda { get; private set; }
    public TransmissorTeste Teste { get; private set; }
    public Internet Internet { get; set; }
    public string ErroTunel { get; private set; }
    public bool TunelAtivo => Adaptador != null && ErroTunel == null;
    readonly object trava = new();
    List<ParWg> ultimosPares = new();

    public string IpPc => Cfg.Rede + ".1";

    public string LanIp
    {
        get
        {
            var lista = RedeWindows.IpsLan();
            if (!string.IsNullOrEmpty(Cfg.LanIp) && lista.Any(l => l.Ip == Cfg.LanIp)) return Cfg.LanIp;
            return lista.FirstOrDefault()?.Ip ?? Cfg.LanIp;
        }
    }

    public void Iniciar()
    {
        Cfg = Config.Carregar();
        Log.Info($"Ponte Gamer iniciando{(Program.Simular ? " (simulação, sem túnel)" : "")}");
        Pareamento = new Pareamento(this);
        // Na simulação tudo fica no loopback (sem rede e sem aviso do firewall).
        var bind = Program.Simular ? IPAddress.Loopback : IPAddress.Any;
        Pareamento.Iniciar(Program.Simular ? 0 : Pareamento.PortaPadrao, bind);
        Teste = new TransmissorTeste(this);
        Teste.Iniciar(bind);
        Sonda = new Sonda(this);

        if (Program.Simular)
        {
            Sonda.Iniciar(IPAddress.Loopback);
        }
        else
        {
            // Firewall primeiro: o pareamento pela rede de casa precisa dele mesmo se o túnel falhar.
            try { RedeWindows.LiberarFirewall(Cfg.Porta, Environment.ProcessPath); } catch (Exception e) { Log.Info("Firewall: " + e.Message); }
            try { SubirTunel(); }
            catch (Exception e) { ErroTunel = e.Message; Log.Info("Erro no túnel: " + e.Message); }
        }
        if (!Program.Simular) _ = Task.Run(async () => { Internet = await Internet.Descobrir(Cfg, LanIp, false); });
        new Thread(Vigiar) { IsBackground = true, Name = "vigia" }.Start();
    }

    void SubirTunel()
    {
        if (!File.Exists(Path.Combine(AppContext.BaseDirectory, "wireguard.dll")))
            throw new Exception("wireguard.dll não encontrada ao lado do PonteGamer.exe");
        var rede = RedeWindows.RedeLivre(Cfg.Rede);
        if (rede != Cfg.Rede && Cfg.Celulares.Count == 0) { Cfg.Rede = rede; Cfg.Salvar(); }
        Adaptador = new AdaptadorWg(NomeAdaptador, Cfg.GuidAdaptador);
        AplicarPares();
        Adaptador.Ligar(true);
        RedeWindows.ConfigurarAdaptador(Adaptador.IndiceInterface, IpPc, Cfg.Mtu);
        if (!RedeWindows.AguardarIp(IpPc, 10000)) Log.Info("Aviso: o IP do túnel demorou para ficar pronto");
        Sonda.Iniciar(IPAddress.Parse(IpPc));
        Log.Info($"Túnel pronto: {IpPc}/24, UDP {Cfg.Porta}, MTU {Cfg.Mtu}, adaptador #{Adaptador.IndiceInterface}, driver {AdaptadorWg.VersaoDriver():X}");
    }

    public void AplicarPares()
    {
        if (Adaptador == null) return;
        // Com retransmissor (só para CGNAT), o PC também precisa falar primeiro com ele (porta do PC = porta do
        // celular + 1) e manter o NAT de casa aberto com keepalive. Sem retransmissor, o PC só responde.
        IPEndPoint relayPc = EndpointRelayPc();
        var pares = Cfg.Celulares.Select(c => new ParWg
        {
            ChavePublica = Convert.FromBase64String(c.Pub),
            IpsPermitidos = { (IPAddress.Parse(c.Ip), (byte)32) },
            Endpoint = relayPc,
            Keepalive = (ushort)(relayPc != null ? 25 : 0), // sem relay, quem mantém o NAT do 4G aberto é o celular
        }).ToList();
        lock (trava) Adaptador.Configurar(Cfg.ChavePrivada(), (ushort)Cfg.Porta, pares);
    }

    IPEndPoint EndpointRelayPc()
    {
        if (string.IsNullOrWhiteSpace(Cfg.Relay)) return null;
        try
        {
            int i = Cfg.Relay.LastIndexOf(':');
            var host = Cfg.Relay[..i].Trim('[', ']');
            int porta = int.Parse(Cfg.Relay[(i + 1)..]);
            var ip = Dns.GetHostAddresses(host).OrderBy(a => a.AddressFamily == AddressFamily.InterNetwork ? 0 : 1).First();
            return new IPEndPoint(ip, porta + 1);
        }
        catch (Exception e) { Log.Info("Retransmissor inválido (" + Cfg.Relay + "): " + e.Message); return null; }
    }

    /// <summary>Lê o estado dos pares a cada 2 s (handshake, bytes, endereço atual do celular).</summary>
    void Vigiar()
    {
        while (true)
        {
            Thread.Sleep(2000);
            if (Adaptador == null) continue;
            try { lock (trava) ultimosPares = Adaptador.LerPares(); } catch { }
        }
    }

    public bool OrigemDoTunel(IPAddress a)
    {
        if (a.IsIPv4MappedToIPv6) a = a.MapToIPv4();
        if (Program.Simular) return IPAddress.IsLoopback(a) || RedeWindows.NaRede(a, Cfg.Rede);
        return RedeWindows.NaRede(a, Cfg.Rede) && !a.Equals(IPAddress.Parse(IpPc));
    }

    public Celular AdicionarCelular(string nome, string pub)
    {
        Celular c;
        lock (trava)
        {
            c = Cfg.Celulares.FirstOrDefault(x => x.Pub == pub);
            if (c == null)
            {
                var usados = Cfg.Celulares.Select(x => x.Ip).ToHashSet();
                int n = 2;
                while (usados.Contains($"{Cfg.Rede}.{n}")) n++;
                c = new Celular { Pub = pub, Ip = $"{Cfg.Rede}.{n}" };
                Cfg.Celulares.Add(c);
            }
            c.Nome = nome.Length > 40 ? nome[..40] : nome;
            c.PareadoEm = DateTime.Now;
            Cfg.Salvar();
        }
        try { AplicarPares(); } catch (Exception e) { Log.Info("Erro ao aplicar par: " + e.Message); }
        return c;
    }

    public void RemoverCelular(string pub)
    {
        lock (trava) { Cfg.Celulares.RemoveAll(c => c.Pub == pub); Cfg.Salvar(); }
        try { AplicarPares(); } catch { }
    }

    /// <summary>Endereços pelos quais o celular tenta alcançar a ponte, em ordem de preferência.</summary>
    public JsonArray Endpoints()
    {
        var a = new JsonArray();
        void Add(string tipo, string host, int porta) => a.Add(new JsonObject { ["tipo"] = tipo, ["host"] = host, ["porta"] = porta });
        if (!string.IsNullOrWhiteSpace(Cfg.Ddns)) Add("dns", Cfg.Ddns.Trim(), Cfg.Porta);
        var inet = Internet;
        string v6 = RedeWindows.Ipv6Global();
        if (inet?.Ipv4Publico != null && inet.Cgnat != "sim") Add("ipv4", inet.Ipv4Publico, Cfg.Porta);
        if (v6 != null) Add("ipv6", v6, Cfg.Porta);
        if (inet?.Ipv4Publico != null && inet.Cgnat == "sim") Add("ipv4", inet.Ipv4Publico, Cfg.Porta); // tenta mesmo assim, por último
        var lan = LanIp;
        if (lan != null) Add("lan", lan, Cfg.Porta);
        if (!string.IsNullOrWhiteSpace(Cfg.Relay) && Cfg.Relay.Contains(':'))
        {
            var i = Cfg.Relay.LastIndexOf(':');
            if (int.TryParse(Cfg.Relay[(i + 1)..], out int pr)) Add("relay", Cfg.Relay[..i].Trim('[', ']'), pr);
        }
        return a;
    }

    public JsonObject DadosParaCelular(Celular c) => new()
    {
        ["v"] = 1,
        ["pcPub"] = Cfg.ChavePublica,
        ["pcNome"] = Environment.MachineName,
        ["tunPc"] = IpPc,
        ["tunCel"] = c.Ip,
        ["lanIp"] = LanIp,
        ["mtu"] = Cfg.Mtu,
        ["porta"] = Cfg.Porta,
        ["sonda"] = Sonda.Porta,
        ["teste"] = TransmissorTeste.PortaTcp,
        ["endpoints"] = Endpoints(),
    };

    /// <summary>Resposta da sonda "PGS1": o que o celular precisa saber com o túnel no ar.</summary>
    public JsonObject EstadoParaCelular(IPAddress origem)
    {
        var par = ParDoIp(origem.ToString());
        return new JsonObject
        {
            ["lanIp"] = LanIp,
            ["mtu"] = Cfg.Mtu,
            ["pcNome"] = Environment.MachineName,
            ["transmissorPorta"] = Cfg.PortaTransmissor,
            ["transmissorAberto"] = RedeWindows.TcpOuvindo(Cfg.PortaTransmissor),
            ["visto"] = par?.Endpoint?.ToString(),
            ["relay"] = EhRelay(par?.Endpoint),
            ["endpoints"] = Endpoints(),
        };
    }

    bool EhRelay(IPEndPoint ep)
    {
        if (ep == null || string.IsNullOrWhiteSpace(Cfg.Relay)) return false;
        try
        {
            var host = Cfg.Relay[..Cfg.Relay.LastIndexOf(':')].Trim('[', ']');
            return Dns.GetHostAddresses(host).Any(a => a.Equals(ep.Address) || a.MapToIPv6().Equals(ep.Address));
        }
        catch { return false; }
    }

    ParWg ParDoIp(string ip)
    {
        var c = Cfg.Celulares.FirstOrDefault(x => x.Ip == ip);
        if (c == null) return null;
        lock (trava) return ultimosPares.FirstOrDefault(p => Convert.ToBase64String(p.ChavePublica) == c.Pub);
    }

    public JsonObject Estado()
    {
        var lan = RedeWindows.IpsLan();
        var cels = new JsonArray();
        foreach (var c in Cfg.Celulares)
        {
            var p = ParDoIp(c.Ip);
            double? hs = p?.UltimoHandshake is DateTime d ? (DateTime.UtcNow - d).TotalSeconds : null;
            cels.Add(new JsonObject
            {
                ["nome"] = c.Nome, ["ip"] = c.Ip, ["pub"] = c.Pub,
                ["handshakeSeg"] = hs, ["conectado"] = hs != null && hs < 180,
                ["rx"] = (long)(p?.Rx ?? 0), ["tx"] = (long)(p?.Tx ?? 0),
                ["endpoint"] = p?.Endpoint?.ToString(), ["relay"] = EhRelay(p?.Endpoint),
            });
        }
        var inet = Internet;
        var pa = Pareamento;
        JsonObject par = new() { ["aberto"] = pa.Aberto, ["resultado"] = pa.UltimoResultado };
        if (pa.Aberto)
        {
            var uri = pa.UriQr(LanIp);
            par["codigo"] = pa.Codigo;
            par["uri"] = uri;
            par["ipPc"] = LanIp;
            par["segundos"] = (int)(pa.Expira - DateTime.UtcNow).TotalSeconds;
            par["qr"] = Qr.Gerar(uri).Svg();
        }
        return new JsonObject
        {
            ["simulacao"] = Program.Simular,
            ["tunel"] = new JsonObject
            {
                ["ativo"] = TunelAtivo || Program.Simular, ["erro"] = ErroTunel, ["porta"] = Cfg.Porta,
                ["ipPc"] = IpPc, ["mtu"] = Cfg.Mtu, ["chave"] = Cfg.ChavePublica,
            },
            ["lan"] = new JsonObject
            {
                ["ip"] = LanIp, ["escolhido"] = Cfg.LanIp ?? "",
                ["opcoes"] = new JsonArray(lan.Select(l => (JsonNode)new JsonObject { ["ip"] = l.Ip, ["nome"] = l.Interface }).ToArray()),
            },
            ["transmissor"] = new JsonObject { ["porta"] = Cfg.PortaTransmissor, ["aberto"] = RedeWindows.TcpOuvindo(Cfg.PortaTransmissor) },
            ["internet"] = inet == null ? new JsonObject { ["ipv6"] = RedeWindows.Ipv6Global(), ["upnp"] = Program.Simular ? "não verificado na simulação" : "verificando…" } : new JsonObject
            {
                ["ipv4"] = inet.Ipv4Publico, ["ipv6"] = inet.Ipv6, ["roteador"] = inet.IpExternoRoteador,
                ["upnp"] = inet.Upnp, ["cgnat"] = inet.Cgnat, ["dica"] = inet.Dica, ["mapeada"] = inet.PortaMapeada,
            },
            ["config"] = new JsonObject { ["ddns"] = Cfg.Ddns, ["relay"] = Cfg.Relay, ["porta"] = Cfg.Porta, ["mtu"] = Cfg.Mtu, ["portaTransmissor"] = Cfg.PortaTransmissor },
            ["celulares"] = cels,
            ["pareamento"] = par,
            ["iniciarComWindows"] = Inicializacao.Ativa(),
            ["log"] = new JsonArray(Log.Recentes.TakeLast(12).Select(l => (JsonNode)l).ToArray()),
        };
    }

    public void SalvarConfig(JsonNode n)
    {
        if (n["ddns"] != null) Cfg.Ddns = ((string)n["ddns"] ?? "").Trim();
        bool reaplicar = false;
        if (n["relay"] != null && ((string)n["relay"] ?? "").Trim() != Cfg.Relay) { Cfg.Relay = ((string)n["relay"] ?? "").Trim(); reaplicar = true; }
        if (n["lanIp"] != null) Cfg.LanIp = (string)n["lanIp"];
        if (n["portaTransmissor"] != null && int.TryParse(n["portaTransmissor"].ToString(), out int pt) && pt > 0 && pt < 65536) Cfg.PortaTransmissor = pt;
        bool reiniciar = false;
        if (n["mtu"] != null && int.TryParse(n["mtu"].ToString(), out int mtu) && mtu >= 1200 && mtu <= 1420 && mtu != Cfg.Mtu) { Cfg.Mtu = mtu; reiniciar = true; }
        if (n["porta"] != null && int.TryParse(n["porta"].ToString(), out int p) && p > 1024 && p < 65536 && p != Cfg.Porta) { Cfg.Porta = p; reiniciar = true; }
        Cfg.Salvar();
        if (reaplicar && !reiniciar && Adaptador != null) { try { AplicarPares(); } catch (Exception e) { Log.Info("Erro ao reaplicar: " + e.Message); } }
        if (reiniciar && Adaptador != null)
        {
            try
            {
                AplicarPares();
                RedeWindows.ConfigurarAdaptador(Adaptador.IndiceInterface, IpPc, Cfg.Mtu);
                RedeWindows.LiberarFirewall(Cfg.Porta, Environment.ProcessPath);
            }
            catch (Exception e) { Log.Info("Erro ao reaplicar: " + e.Message); }
        }
    }

    public void Parar()
    {
        Sonda?.Parar();
        Adaptador?.Dispose();
        Adaptador = null;
    }
}

/// <summary>Iniciar com o Windows (tarefa agendada com privilégio, sem pedir UAC a cada logon).</summary>
static class Inicializacao
{
    const string Tarefa = "Ponte Gamer";
    static bool? cache;
    public static bool Ativa()
    {
        if (Program.Simular) return false;
        if (cache is bool b) return b;
        try { cache = RedeWindows.Rodar("schtasks", $"/Query /TN \"{Tarefa}\"").codigo == 0; } catch { cache = false; }
        return cache.Value;
    }
    public static void Definir(bool ligar)
    {
        cache = null;
        if (ligar)
            RedeWindows.Rodar("schtasks", $"/Create /F /TN \"{Tarefa}\" /SC ONLOGON /RL HIGHEST /TR \"\\\"{Environment.ProcessPath}\\\" --bandeja\"");
        else
            RedeWindows.Rodar("schtasks", $"/Delete /F /TN \"{Tarefa}\"");
    }
}
