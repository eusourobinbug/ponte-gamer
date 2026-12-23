using System.Runtime.InteropServices;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace PonteGamer;

public class Celular
{
    public string Nome { get; set; }
    public string Pub { get; set; }        // chave pública WireGuard do celular (base64)
    public string Ip { get; set; }         // IP do celular dentro do túnel (ex.: 10.77.0.2)
    public DateTime PareadoEm { get; set; }
}

public class Config
{
    public string ChavePrivadaProtegida { get; set; }   // DPAPI (máquina) em base64
    public string ChavePublica { get; set; }
    public int Porta { get; set; } = 51820;              // única porta que precisa ser aberta no roteador (UDP)
    public string Rede { get; set; } = "10.77.0";       // /24 do túnel; .1 = PC
    public int Mtu { get; set; } = 1280;
    public string LanIp { get; set; }                    // vazio = automático
    public string Ddns { get; set; } = "";               // nome fixo opcional (DuckDNS, No-IP...)
    public string Relay { get; set; } = "";              // host:porta de um retransmissor opcional (experimental)
    public int PortaTransmissor { get; set; } = 9000;    // só para mostrar se o streaming está aberto
    public Guid GuidAdaptador { get; set; } = Guid.NewGuid();
    public List<Celular> Celulares { get; set; } = new();

    public static string Pasta => Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.CommonApplicationData), "PonteGamer");
    static string Arquivo => Path.Combine(Pasta, Program.Simular ? "config-simulacao.json" : "config.json");
    static readonly JsonSerializerOptions Opc = new() { WriteIndented = true, DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull };

    public static Config Carregar()
    {
        Config c = null;
        try { if (File.Exists(Arquivo)) c = JsonSerializer.Deserialize<Config>(File.ReadAllText(Arquivo), Opc); } catch { }
        c ??= new Config();
        if (string.IsNullOrEmpty(c.ChavePrivadaProtegida))
        {
            var priv = X25519.NovaChavePrivada();
            c.ChavePrivadaProtegida = Convert.ToBase64String(Dpapi.Proteger(priv));
            c.ChavePublica = Convert.ToBase64String(X25519.ChavePublica(priv));
            c.Salvar();
        }
        return c;
    }

    public byte[] ChavePrivada() => Dpapi.Desproteger(Convert.FromBase64String(ChavePrivadaProtegida));

    public void Salvar()
    {
        Directory.CreateDirectory(Pasta);
        var tmp = Arquivo + ".tmp";
        File.WriteAllText(tmp, JsonSerializer.Serialize(this, Opc));
        File.Move(tmp, Arquivo, true);
    }
}

/// <summary>Protege a chave privada do PC com o DPAPI do Windows (escopo da máquina).</summary>
static class Dpapi
{
    [StructLayout(LayoutKind.Sequential)] struct Blob { public int Tam; public IntPtr Dados; }
    [DllImport("crypt32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    static extern bool CryptProtectData(ref Blob entrada, string desc, IntPtr ent, IntPtr res, IntPtr prompt, int flags, ref Blob saida);
    [DllImport("crypt32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    static extern bool CryptUnprotectData(ref Blob entrada, IntPtr desc, IntPtr ent, IntPtr res, IntPtr prompt, int flags, ref Blob saida);
    [DllImport("kernel32.dll")] static extern IntPtr LocalFree(IntPtr p);
    const int UI_FORBIDDEN = 1, LOCAL_MACHINE = 4;

    public static byte[] Proteger(byte[] d) => Rodar(d, true);
    public static byte[] Desproteger(byte[] d) => Rodar(d, false);

    static byte[] Rodar(byte[] d, bool proteger)
    {
        var h = GCHandle.Alloc(d, GCHandleType.Pinned);
        try
        {
            var e = new Blob { Tam = d.Length, Dados = h.AddrOfPinnedObject() };
            var s = new Blob();
            bool ok = proteger
                ? CryptProtectData(ref e, "Ponte Gamer", IntPtr.Zero, IntPtr.Zero, IntPtr.Zero, UI_FORBIDDEN | LOCAL_MACHINE, ref s)
                : CryptUnprotectData(ref e, IntPtr.Zero, IntPtr.Zero, IntPtr.Zero, IntPtr.Zero, UI_FORBIDDEN, ref s);
            if (!ok) throw new System.ComponentModel.Win32Exception(Marshal.GetLastWin32Error());
            var r = new byte[s.Tam];
            Marshal.Copy(s.Dados, r, 0, s.Tam);
            LocalFree(s.Dados);
            return r;
        }
        finally { h.Free(); }
    }
}
