using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json.Nodes;

namespace PonteGamer;

/// <summary>
/// Painel da Ponte Gamer: página local em http://127.0.0.1:47800 (só no próprio PC).
/// Proteções: só escuta no loopback, confere o cabeçalho Host (contra DNS rebinding) e
/// toda ação exige um token aleatório que só a página servida pelo próprio programa conhece.
/// </summary>
public class PainelWeb
{
    public const int PortaPadrao = 47800;
    readonly Ponte ponte;
    readonly string token = Convert.ToHexString(RandomNumberGenerator.GetBytes(16));
    TcpListener ouvinte;
    public int Porta { get; private set; }
    public event Action PedidoSair;

    public PainelWeb(Ponte p) { ponte = p; }

    static readonly Dictionary<string, string> Estaticos = new()
    {
        ["/robin-bug.webp"] = "image/webp", ["/icone.png"] = "image/png",
        ["/ChakraPetch-SemiBold.ttf"] = "font/ttf", ["/Inter-Regular.ttf"] = "font/ttf",
        ["/Inter-SemiBold.ttf"] = "font/ttf", ["/JetBrainsMono-Medium.ttf"] = "font/ttf",
    };

    public void Iniciar(int porta)
    {
        ouvinte = new TcpListener(IPAddress.Loopback, porta);
        ouvinte.Start();
        Porta = ((IPEndPoint)ouvinte.LocalEndpoint).Port;
        _ = Task.Run(async () =>
        {
            while (true)
            {
                TcpClient c;
                try { c = await ouvinte.AcceptTcpClientAsync(); } catch { return; }
                _ = Task.Run(() => Atender(c));
            }
        });
    }

    public string Url => $"http://127.0.0.1:{Porta}/";

    async Task Atender(TcpClient c)
    {
        using (c)
        {
            try
            {
                var s = c.GetStream();
                var leitor = new StreamReader(s, Encoding.UTF8, false, 8192, true);
                var primeira = await leitor.ReadLineAsync();
                if (primeira == null) return;
                var partes = primeira.Split(' ');
                if (partes.Length < 2) return;
                string metodo = partes[0], caminho = partes[1];
                var cab = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
                string l;
                while (!string.IsNullOrEmpty(l = await leitor.ReadLineAsync()))
                {
                    int i = l.IndexOf(':');
                    if (i > 0) cab[l[..i].Trim()] = l[(i + 1)..].Trim();
                }
                string corpo = "";
                if (cab.TryGetValue("Content-Length", out var cl) && int.TryParse(cl, out int n) && n > 0 && n < 65536)
                {
                    var buf = new char[n];
                    int lidos = 0;
                    while (lidos < n) { int r = await leitor.ReadAsync(buf, lidos, n - lidos); if (r <= 0) break; lidos += r; }
                    corpo = new string(buf, 0, lidos);
                }
                var host = cab.GetValueOrDefault("Host", "");
                if (host != $"127.0.0.1:{Porta}" && host != $"localhost:{Porta}") { await Responder(s, 403, "text/plain", "Proibido"); return; }

                if (metodo == "GET" && (caminho == "/" || caminho.StartsWith("/?")))
                {
                    var html = Recurso("index.html").Replace("__TOKEN__", token);
                    await Responder(s, 200, "text/html; charset=utf-8", html);
                    return;
                }
                if (metodo == "GET" && Estaticos.TryGetValue(caminho, out var tipoEst))
                {
                    await Responder(s, 200, tipoEst, RecursoBytes(caminho[1..]), "public, max-age=86400");
                    return;
                }
                if (!caminho.StartsWith("/api/")) { await Responder(s, 404, "text/plain", "Não encontrado"); return; }
                if (cab.GetValueOrDefault("X-Token") != token) { await Responder(s, 403, "text/plain", "Token inválido"); return; }

                JsonNode resp = await Api(metodo, caminho, string.IsNullOrEmpty(corpo) ? new JsonObject() : JsonNode.Parse(corpo));
                await Responder(s, 200, "application/json; charset=utf-8", resp?.ToJsonString() ?? "{}");
            }
            catch (Exception e)
            {
                try { await Responder(c.GetStream(), 500, "application/json", new JsonObject { ["erro"] = e.Message }.ToJsonString()); } catch { }
            }
        }
    }

    async Task<JsonNode> Api(string metodo, string caminho, JsonNode corpo)
    {
        switch (caminho)
        {
            case "/api/estado": return ponte.Estado();
            case "/api/parear/abrir": ponte.Pareamento.Abrir(); return ponte.Estado();
            case "/api/parear/fechar": ponte.Pareamento.Fechar(); return ponte.Estado();
            case "/api/celular/remover": ponte.RemoverCelular((string)corpo["pub"]); return ponte.Estado();
            case "/api/config": ponte.SalvarConfig(corpo); return ponte.Estado();
            case "/api/internet":
                ponte.Internet = await Internet.Descobrir(ponte.Cfg, ponte.LanIp, (bool?)corpo["mapear"] ?? false);
                return ponte.Estado();
            case "/api/iniciar-com-windows": Inicializacao.Definir((bool?)corpo["ligar"] ?? false); return ponte.Estado();
            case "/api/sair": _ = Task.Delay(300).ContinueWith(_ => PedidoSair?.Invoke()); return new JsonObject { ["ok"] = true };
        }
        return new JsonObject { ["erro"] = "rota desconhecida" };
    }

    static Task Responder(Stream s, int codigo, string tipo, string texto) => Responder(s, codigo, tipo, Encoding.UTF8.GetBytes(texto));

    static async Task Responder(Stream s, int codigo, string tipo, byte[] corpo, string cache = "no-store")
    {
        var cab = $"HTTP/1.1 {codigo} OK\r\nContent-Type: {tipo}\r\nContent-Length: {corpo.Length}\r\nCache-Control: {cache}\r\n" +
                  "X-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n";
        await s.WriteAsync(Encoding.ASCII.GetBytes(cab));
        await s.WriteAsync(corpo);
    }

    static string Recurso(string nome) => Encoding.UTF8.GetString(RecursoBytes(nome));
    static byte[] RecursoBytes(string nome)
    {
        using var st = typeof(PainelWeb).Assembly.GetManifestResourceStream("web/" + nome);
        using var ms = new MemoryStream();
        st.CopyTo(ms);
        return ms.ToArray();
    }
}
