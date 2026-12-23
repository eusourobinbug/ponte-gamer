using System.Buffers.Binary;
using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.Json.Nodes;

namespace PonteGamer;

/// <summary>
/// Sonda de latência/perda e estado, no IP do PC dentro do túnel (ex.: 10.77.0.1:47802).
/// Só existe dentro do túnel: não fica exposta na rede de casa nem na internet.
///  "PGE1" + seq + carimbo + enchimento  → devolve igual com "PGR1" (mesmo tamanho: serve de teste de MTU)
///  "PGS1"                               → JSON com o estado do PC (IP local, transmissor aberto...)
/// </summary>
public class Sonda
{
    public const int Porta = 47802;
    readonly Ponte ponte;
    UdpClient udp;

    public Sonda(Ponte p) { ponte = p; }

    /// <summary>Abre o socket no IP do túnel; tenta por até 30 s (o Windows demora a liberar o IP novo).</summary>
    public void Iniciar(IPAddress ip)
    {
        new Thread(() =>
        {
            for (int i = 0; i < 60; i++)
            {
                try { udp = new UdpClient(new IPEndPoint(ip, Porta)); break; }
                catch { Thread.Sleep(500); }
            }
            if (udp == null) { Log.Info($"Sonda: não consegui abrir {ip}:{Porta}"); return; }
            try { udp.Client.IOControl(-1744830452 /* SIO_UDP_CONNRESET */, new byte[4], null); } catch { }
            Log.Info($"Sonda pronta em {ip}:{Porta}");
            Laco();
        }) { IsBackground = true, Name = "sonda", Priority = ThreadPriority.AboveNormal }.Start();
    }

    void Laco()
    {
        var de = new IPEndPoint(IPAddress.Any, 0);
        while (true)
        {
            byte[] d;
            try { d = udp.Receive(ref de); } catch (ObjectDisposedException) { return; } catch { continue; }
            if (d.Length < 4 || !ponte.OrigemDoTunel(de.Address)) continue;
            try
            {
                if (d[0] == 'P' && d[1] == 'G' && d[2] == 'E' && d[3] == '1')
                {
                    d[2] = (byte)'R';
                    udp.Send(d, d.Length, de);
                }
                else if (d[0] == 'P' && d[1] == 'G' && d[2] == 'S' && d[3] == '1')
                {
                    var r = Encoding.UTF8.GetBytes("PGT1" + ponte.EstadoParaCelular(de.Address).ToJsonString());
                    udp.Send(r, r.Length, de);
                }
            }
            catch { }
        }
    }

    public void Parar() { try { udp?.Close(); } catch { } }
}

/// <summary>
/// "Transmissor de teste": imita o jeito do app de streaming usar a rede, em portas próprias, para
/// validar a ponte sem depender do streaming:
///   1. TCP no IP LOCAL do PC (porta 47803): o celular diz qual porta UDP ele abriu para receber;
///   2. o PC responde pelo TCP qual IP de origem ele viu (tem que ser o IP do celular no túnel);
///   3. UDP de "controle" do celular para o IP local do PC (porta 47804), conferindo que a origem
///      é o mesmo IP da conexão TCP (o streaming faz essa mesma checagem);
///   4. UDP de "vídeo" do PC para a porta negociada no passo 1, de outro socket, com pacotes do
///      tamanho dos do streaming (1197 bytes de carga), no ritmo pedido, enquanto o controle
///      continua sendo medido (mostra se o vídeo atrasa o joystick).
/// </summary>
public class TransmissorTeste
{
    public const int PortaTcp = 47803, PortaUdp = 47804;
    readonly Ponte ponte;
    TcpListener tcp;
    UdpClient entrada;
    readonly Socket midia = new(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
    readonly Dictionary<string, (IPEndPoint destino, StreamWriter w)> sessoes = new();

    [DllImport("winmm.dll")] static extern uint timeBeginPeriod(uint ms);

    public TransmissorTeste(Ponte p) { ponte = p; }

    public void Iniciar(IPAddress ip)
    {
        midia.SendBufferSize = 4 * 1024 * 1024;
        tcp = new TcpListener(ip, PortaTcp);
        tcp.Start();
        entrada = new UdpClient(new IPEndPoint(ip, PortaUdp));
        try { entrada.Client.IOControl(-1744830452, new byte[4], null); } catch { }
        _ = Task.Run(AceitarTcp);
        new Thread(LacoEntrada) { IsBackground = true, Name = "teste-entrada", Priority = ThreadPriority.Highest }.Start();
    }

    async Task AceitarTcp()
    {
        while (true)
        {
            TcpClient c;
            try { c = await tcp.AcceptTcpClientAsync(); } catch { return; }
            _ = Task.Run(() => Sessao(c));
        }
    }

    async Task Sessao(TcpClient c)
    {
        var remoto = (IPEndPoint)c.Client.RemoteEndPoint;
        var ip = remoto.Address.IsIPv4MappedToIPv6 ? remoto.Address.MapToIPv4() : remoto.Address;
        if (!ponte.OrigemDoTunel(ip)) { c.Close(); return; }
        c.NoDelay = true;
        string chave = ip.ToString();
        using (c)
        {
            var s = c.GetStream();
            var r = new StreamReader(s, Encoding.UTF8);
            var w = new StreamWriter(s, new UTF8Encoding(false)) { AutoFlush = true, NewLine = "\n" };
            try
            {
                while (true)
                {
                    var linha = await r.ReadLineAsync();
                    if (linha == null) break;
                    var m = JsonNode.Parse(linha);
                    string t = (string)m["t"];
                    if (t == "ola")
                    {
                        int porta = (int)m["porta"];
                        lock (sessoes) sessoes[chave] = (new IPEndPoint(ip, porta), w);
                        var local = (IPEndPoint)c.Client.LocalEndPoint;
                        await w.WriteLineAsync(new JsonObject
                        {
                            ["t"] = "ok", ["ip_visto"] = chave, ["ip_local"] = local.Address.ToString(),
                            ["porta_entrada"] = PortaUdp
                        }.ToJsonString());
                        Log.Info($"Teste: sessão de {chave} (TCP em {local}, vídeo para a porta {porta})");
                    }
                    else if (t == "carga")
                    {
                        double mbps = Math.Clamp((double?)m["mbps"] ?? 15, 0.5, 200);
                        double seg = Math.Clamp((double?)m["seg"] ?? 5, 1, 30);
                        int tam = Math.Clamp((int?)m["tam"] ?? 1197, 64, 1452);
                        IPEndPoint destino;
                        lock (sessoes) destino = sessoes.TryGetValue(chave, out var x) ? x.destino : null;
                        if (destino == null) continue;
                        long enviados = await Task.Run(() => Rajada(destino, mbps, seg, tam));
                        await w.WriteLineAsync(new JsonObject { ["t"] = "fim_carga", ["enviados"] = enviados }.ToJsonString());
                    }
                    else if (t == "ping")
                    {
                        await w.WriteLineAsync(new JsonObject { ["t"] = "pong", ["ts"] = m["ts"]?.DeepClone() }.ToJsonString());
                    }
                }
            }
            catch { }
            finally { lock (sessoes) sessoes.Remove(chave); }
        }
    }

    /// <summary>Recebe o "controle" (UDP) e devolve pelo caminho do "vídeo" (porta negociada).</summary>
    void LacoEntrada()
    {
        var de = new IPEndPoint(IPAddress.Any, 0);
        while (true)
        {
            byte[] d;
            try { d = entrada.Receive(ref de); } catch (ObjectDisposedException) { return; } catch { continue; }
            if (d.Length < 16 || d[0] != 'P' || d[1] != 'G' || d[2] != 'C' || d[3] != '1') continue;
            IPEndPoint destino;
            lock (sessoes) destino = sessoes.TryGetValue(de.Address.ToString(), out var x) ? x.destino : null;
            if (destino == null) continue; // origem diferente da conexão TCP: igual ao streaming, ignora
            d[3] = (byte)'2';
            try { midia.SendTo(d, destino); } catch { }
        }
    }

    long Rajada(IPEndPoint destino, double mbps, double seg, int tam)
    {
        timeBeginPeriod(1);
        var pacote = new byte[tam];
        pacote[0] = (byte)'P'; pacote[1] = (byte)'G'; pacote[2] = (byte)'V'; pacote[3] = (byte)'1';
        double bytesPorSeg = mbps * 1_000_000 / 8;
        var sw = Stopwatch.StartNew();
        long seq = 0;
        while (sw.Elapsed.TotalSeconds < seg)
        {
            // Ritmo espalhado (como o streaming faz), sem rajadas grandes.
            long devidos = (long)(sw.Elapsed.TotalSeconds * bytesPorSeg / tam);
            while (seq < devidos)
            {
                BinaryPrimitives.WriteUInt32LittleEndian(pacote.AsSpan(4), (uint)seq);
                try { midia.SendTo(pacote, destino); } catch { }
                seq++;
            }
            Thread.Sleep(1);
        }
        return seq;
    }
}
