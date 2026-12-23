using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace PonteGamer;

/// <summary>
/// Pareamento pela rede de casa (só na primeira vez). O PC mostra um QR (com um segredo de 128 bits e
/// a chave pública do PC) e um código de 8 letras para digitar. O celular manda a chave pública dele
/// autenticada com HMAC-SHA256 do segredo; o PC responde com os dados do túnel, também autenticados.
/// A janela fica aberta 5 minutos e fecha após 5 tentativas erradas ou o primeiro pareamento.
/// Nenhuma chave privada sai de nenhum aparelho.
/// </summary>
public class Pareamento
{
    public const int PortaPadrao = 47801;
    const string Alfabeto = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    readonly Ponte ponte;
    TcpListener ouvinte;
    public int Porta { get; private set; }
    public bool Aberto => DateTime.UtcNow < expira;
    DateTime expira = DateTime.MinValue;
    byte[] tokenQr;
    public string Codigo { get; private set; }
    int falhas;
    public string UltimoResultado { get; private set; } = "";
    public DateTime Expira => expira;

    public Pareamento(Ponte p) { ponte = p; }

    public void Iniciar(int porta, IPAddress ip)
    {
        ouvinte = new TcpListener(ip, porta);
        ouvinte.Start();
        Porta = ((IPEndPoint)ouvinte.LocalEndpoint).Port;
        _ = Task.Run(Aceitar);
    }

    public void Abrir()
    {
        tokenQr = RandomNumberGenerator.GetBytes(16);
        var c = new char[8];
        var r = RandomNumberGenerator.GetBytes(8);
        for (int i = 0; i < 8; i++) c[i] = Alfabeto[r[i] % 32];
        Codigo = new string(c, 0, 4) + "-" + new string(c, 4, 4);
        falhas = 0;
        expira = DateTime.UtcNow.AddMinutes(5);
        UltimoResultado = "";
    }

    public void Fechar() { expira = DateTime.MinValue; }

    public string UriQr(string lanIp) =>
        $"pontegamer://parear?h={lanIp}&p={Porta}&k={B64Url(tokenQr)}&pk={B64Url(Convert.FromBase64String(ponte.Cfg.ChavePublica))}";

    static string B64Url(byte[] b) => Convert.ToBase64String(b).TrimEnd('=').Replace('+', '-').Replace('/', '_');

    public static string Normalizar(string codigo) =>
        new string((codigo ?? "").ToUpperInvariant().Where(ch => Alfabeto.Contains(ch)).ToArray());

    async Task Aceitar()
    {
        while (true)
        {
            TcpClient c;
            try { c = await ouvinte.AcceptTcpClientAsync(); } catch { return; }
            _ = Task.Run(() => Atender(c));
        }
    }

    async Task Atender(TcpClient c)
    {
        using (c)
        {
            try
            {
                var remoto = ((IPEndPoint)c.Client.RemoteEndPoint).Address;
                // Pareamento só pela rede local (ou loopback nos testes); nunca pela internet.
                if (!RedeWindows.EhPrivado(remoto)) return;
                c.ReceiveTimeout = 8000;
                var s = c.GetStream();
                var leitor = new StreamReader(s, Encoding.UTF8);
                var linha = await leitor.ReadLineAsync().WaitAsync(TimeSpan.FromSeconds(8));
                string resp = Processar(linha, remoto.ToString());
                var bytes = Encoding.UTF8.GetBytes(resp + "\n");
                await s.WriteAsync(bytes);
            }
            catch { }
        }
    }

    string Erro(string msg) => new JsonObject { ["erro"] = msg }.ToJsonString();

    public string Processar(string linha, string origem)
    {
        if (!Aberto) return Erro("O pareamento não está aberto no PC. Clique em \"Parear celular\" no painel da Ponte Gamer.");
        JsonNode req;
        try { req = JsonNode.Parse(linha ?? ""); } catch { return Erro("Pedido inválido"); }
        string d = (string)req?["d"], mac = (string)req?["mac"];
        if (d == null || mac == null) return Erro("Pedido inválido");

        byte[] segredo = null;
        foreach (var cand in new[] { tokenQr, Encoding.UTF8.GetBytes(Normalizar(Codigo)) })
            if (CryptographicOperations.FixedTimeEquals(Hmac(cand, "PG1-REQ|" + d), SafeB64(mac))) { segredo = cand; break; }
        if (segredo == null)
        {
            if (++falhas >= 5) { Fechar(); UltimoResultado = "Pareamento fechado: código errado 5 vezes."; }
            return Erro("Código de pareamento errado.");
        }

        var dados = JsonNode.Parse(Encoding.UTF8.GetString(Convert.FromBase64String(d)));
        string pub = (string)dados["pub"], nome = (string)dados["nome"] ?? "Celular", nonce = (string)dados["n"];
        byte[] pubBytes;
        try { pubBytes = Convert.FromBase64String(pub); } catch { return Erro("Chave inválida"); }
        if (pubBytes.Length != 32 || string.IsNullOrEmpty(nonce)) return Erro("Chave inválida");

        var cel = ponte.AdicionarCelular(nome, pub);
        var resposta = ponte.DadosParaCelular(cel);
        string dr = Convert.ToBase64String(Encoding.UTF8.GetBytes(resposta.ToJsonString()));
        Fechar();
        UltimoResultado = $"{nome} pareado ({cel.Ip}).";
        Log.Info($"Pareado: {nome} {cel.Ip} a partir de {origem}");
        return new JsonObject { ["d"] = dr, ["mac"] = Convert.ToBase64String(Hmac(segredo, "PG1-RESP|" + nonce + "|" + dr)) }.ToJsonString();
    }

    public static byte[] Hmac(byte[] chave, string msg) => HMACSHA256.HashData(chave, Encoding.UTF8.GetBytes(msg));
    static byte[] SafeB64(string s) { try { return Convert.FromBase64String(s); } catch { return new byte[32]; } }
}
