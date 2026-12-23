using System.Text;

namespace PonteGamer;

/// <summary>
/// Gerador de QR code (modo byte, correção M, versões 1–20), conforme a ISO/IEC 18004.
/// Verificado módulo a módulo contra a biblioteca Python "qrcode" (ver Testes).
/// </summary>
public class Qr
{
    public readonly int Versao, Tamanho, Mascara;
    public readonly bool[,] Modulos; // [y, x]
    readonly bool[,] funcao;

    static readonly int[] EccPorBlocoM = { -1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26 };
    static readonly int[] BlocosM = { -1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16 };
    const int BitsFormatoM = 0;

    public static Qr Gerar(string texto, int mascara = -1, int versaoMin = 1)
    {
        var dados = Encoding.UTF8.GetBytes(texto);
        for (int v = versaoMin; v <= 20; v++)
        {
            int cap = CodewordsDados(v) * 8;
            int usados = 4 + (v < 10 ? 8 : 16) + dados.Length * 8;
            if (usados <= cap) return new Qr(v, dados, mascara);
        }
        throw new ArgumentException("Texto grande demais para o QR");
    }

    static int ModulosBrutos(int v)
    {
        int r = (16 * v + 128) * v + 64;
        if (v >= 2) { int n = v / 7 + 2; r -= (25 * n - 10) * n - 55; if (v >= 7) r -= 36; }
        return r;
    }
    static int CodewordsDados(int v) => ModulosBrutos(v) / 8 - EccPorBlocoM[v] * BlocosM[v];

    Qr(int v, byte[] dados, int mascara)
    {
        Versao = v; Tamanho = v * 4 + 17;
        Modulos = new bool[Tamanho, Tamanho];
        funcao = new bool[Tamanho, Tamanho];

        // Bits: modo byte (0100), contagem, dados, terminador, alinhamento e enchimento.
        var bits = new List<bool>();
        void Add(int val, int n) { for (int i = n - 1; i >= 0; i--) bits.Add(((val >> i) & 1) != 0); }
        Add(4, 4); Add(dados.Length, v < 10 ? 8 : 16);
        foreach (var b in dados) Add(b, 8);
        int cap = CodewordsDados(v) * 8;
        Add(0, Math.Min(4, cap - bits.Count));
        Add(0, (8 - bits.Count % 8) % 8);
        for (int pad = 0xEC; bits.Count < cap; pad ^= 0xEC ^ 0x11) Add(pad, 8);
        var cw = new byte[bits.Count / 8];
        for (int i = 0; i < bits.Count; i++) if (bits[i]) cw[i >> 3] |= (byte)(1 << (7 - (i & 7)));

        DesenharFuncoes();
        var tudo = EccIntercalar(cw);
        DesenharCodewords(tudo);

        if (mascara < 0)
        {
            int melhor = int.MaxValue;
            for (int m = 0; m < 8; m++)
            {
                AplicarMascara(m); DesenharFormato(m);
                int p = Penalidade();
                if (p < melhor) { melhor = p; mascara = m; }
                AplicarMascara(m);
            }
        }
        Mascara = mascara;
        AplicarMascara(mascara);
        DesenharFormato(mascara);
    }

    void Set(int x, int y, bool escuro) { Modulos[y, x] = escuro; funcao[y, x] = true; }

    void DesenharFuncoes()
    {
        for (int i = 0; i < Tamanho; i++) { Set(6, i, i % 2 == 0); Set(i, 6, i % 2 == 0); }
        Finder(3, 3); Finder(Tamanho - 4, 3); Finder(3, Tamanho - 4);
        var pos = PosicoesAlinhamento();
        int n = pos.Length;
        for (int i = 0; i < n; i++)
            for (int j = 0; j < n; j++)
                if (!((i == 0 && j == 0) || (i == 0 && j == n - 1) || (i == n - 1 && j == 0)))
                    Alinhamento(pos[i], pos[j]);
        DesenharFormato(0);
        if (Versao >= 7)
        {
            int rem = Versao;
            for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >> 11) * 0x1F25);
            long b = ((long)Versao << 12) | (long)rem;
            for (int i = 0; i < 18; i++)
            {
                bool bit = ((b >> i) & 1) != 0;
                int a = Tamanho - 11 + i % 3, c = i / 3;
                Set(a, c, bit); Set(c, a, bit);
            }
        }
    }

    void Finder(int cx, int cy)
    {
        for (int dy = -4; dy <= 4; dy++)
            for (int dx = -4; dx <= 4; dx++)
            {
                int d = Math.Max(Math.Abs(dx), Math.Abs(dy)), x = cx + dx, y = cy + dy;
                if (x >= 0 && x < Tamanho && y >= 0 && y < Tamanho) Set(x, y, d != 2 && d != 4);
            }
    }

    void Alinhamento(int cx, int cy)
    {
        for (int dy = -2; dy <= 2; dy++)
            for (int dx = -2; dx <= 2; dx++)
                Set(cx + dx, cy + dy, Math.Max(Math.Abs(dx), Math.Abs(dy)) != 1);
    }

    int[] PosicoesAlinhamento()
    {
        if (Versao == 1) return Array.Empty<int>();
        int n = Versao / 7 + 2;
        int passo = (Versao * 4 + n * 2 + 1) / (n * 2 - 2) * 2;
        var r = new int[n];
        r[0] = 6;
        for (int i = n - 1, p = Tamanho - 7; i >= 1; i--, p -= passo) r[i] = p;
        return r;
    }

    void DesenharFormato(int mascara)
    {
        int d = BitsFormatoM << 3 | mascara, rem = d;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >> 9) * 0x537);
        int bits = (d << 10 | rem) ^ 0x5412;
        bool B(int i) => ((bits >> i) & 1) != 0;
        for (int i = 0; i <= 5; i++) Set(8, i, B(i));
        Set(8, 7, B(6)); Set(8, 8, B(7)); Set(7, 8, B(8));
        for (int i = 9; i < 15; i++) Set(14 - i, 8, B(i));
        for (int i = 0; i < 8; i++) Set(Tamanho - 1 - i, 8, B(i));
        for (int i = 8; i < 15; i++) Set(8, Tamanho - 15 + i, B(i));
        Set(8, Tamanho - 8, true);
    }

    byte[] EccIntercalar(byte[] dados)
    {
        int nBlocos = BlocosM[Versao], eccLen = EccPorBlocoM[Versao];
        int brutos = ModulosBrutos(Versao) / 8;
        int curtos = nBlocos - brutos % nBlocos, lenCurto = brutos / nBlocos;
        var divisor = Divisor(eccLen);
        var blocos = new List<byte[]>();
        for (int i = 0, k = 0; i < nBlocos; i++)
        {
            int datLen = lenCurto - eccLen + (i < curtos ? 0 : 1);
            var dat = dados.AsSpan(k, datLen).ToArray(); k += datLen;
            var ecc = Resto(dat, divisor);
            var bloco = new byte[lenCurto + 1];
            if (i < curtos) { dat.CopyTo(bloco, 0); ecc.CopyTo(bloco, datLen + 1); }
            else { dat.CopyTo(bloco, 0); ecc.CopyTo(bloco, datLen); }
            blocos.Add(bloco);
        }
        var r = new List<byte>();
        for (int i = 0; i < lenCurto + 1; i++)
            for (int j = 0; j < blocos.Count; j++)
                if (i != lenCurto - eccLen || j >= curtos) r.Add(blocos[j][i]);
        return r.ToArray();
    }

    static byte Mul(int x, int y)
    {
        int z = 0;
        for (int i = 7; i >= 0; i--) { z = (z << 1) ^ ((z >> 7) * 0x11D); z ^= ((y >> i) & 1) * x; }
        return (byte)z;
    }

    static byte[] Divisor(int grau)
    {
        var r = new byte[grau]; r[grau - 1] = 1;
        int raiz = 1;
        for (int i = 0; i < grau; i++)
        {
            for (int j = 0; j < grau; j++)
            {
                r[j] = Mul(r[j], raiz);
                if (j + 1 < grau) r[j] ^= r[j + 1];
            }
            raiz = Mul(raiz, 2);
        }
        return r;
    }

    static byte[] Resto(byte[] dados, byte[] div)
    {
        var r = new byte[div.Length];
        foreach (var b in dados)
        {
            int f = b ^ r[0];
            Array.Copy(r, 1, r, 0, r.Length - 1); r[^1] = 0;
            for (int i = 0; i < r.Length; i++) r[i] ^= Mul(div[i], f);
        }
        return r;
    }

    void DesenharCodewords(byte[] d)
    {
        int i = 0;
        for (int dir = Tamanho - 1; dir >= 1; dir -= 2)
        {
            if (dir == 6) dir = 5;
            for (int vert = 0; vert < Tamanho; vert++)
                for (int j = 0; j < 2; j++)
                {
                    int x = dir - j;
                    bool subindo = ((dir + 1) & 2) == 0;
                    int y = subindo ? Tamanho - 1 - vert : vert;
                    if (!funcao[y, x] && i < d.Length * 8)
                    {
                        Modulos[y, x] = ((d[i >> 3] >> (7 - (i & 7))) & 1) != 0;
                        i++;
                    }
                }
        }
    }

    void AplicarMascara(int m)
    {
        for (int y = 0; y < Tamanho; y++)
            for (int x = 0; x < Tamanho; x++)
            {
                if (funcao[y, x]) continue;
                bool inv = m switch
                {
                    0 => (x + y) % 2 == 0,
                    1 => y % 2 == 0,
                    2 => x % 3 == 0,
                    3 => (x + y) % 3 == 0,
                    4 => (x / 3 + y / 2) % 2 == 0,
                    5 => x * y % 2 + x * y % 3 == 0,
                    6 => (x * y % 2 + x * y % 3) % 2 == 0,
                    _ => ((x + y) % 2 + x * y % 3) % 2 == 0,
                };
                if (inv) Modulos[y, x] = !Modulos[y, x];
            }
    }

    int Penalidade()
    {
        int p = 0, n = Tamanho, escuros = 0;
        for (int a = 0; a < n; a++)
        {
            int runL = 0, runC = 0; bool corL = false, corC = false;
            for (int b = 0; b < n; b++)
            {
                bool l = Modulos[a, b], c = Modulos[b, a];
                if (l) escuros++;
                if (b > 0 && l == corL) { runL++; if (runL == 5) p += 3; else if (runL > 5) p++; } else { corL = l; runL = 1; }
                if (b > 0 && c == corC) { runC++; if (runC == 5) p += 3; else if (runC > 5) p++; } else { corC = c; runC = 1; }
                if (a < n - 1 && b < n - 1 && l == Modulos[a, b + 1] && l == Modulos[a + 1, b] && l == Modulos[a + 1, b + 1]) p += 3;
                if (b <= n - 11)
                {
                    if (Padrao(i => Modulos[a, b + i])) p += 40;
                    if (Padrao(i => Modulos[b + i, a])) p += 40;
                }
            }
        }
        int k = Math.Abs(escuros * 20 - n * n * 10) / (n * n);
        return p + k * 10;
    }

    static readonly bool[] P1 = { true, false, true, true, true, false, true, false, false, false, false };
    static bool Padrao(Func<int, bool> m)
    {
        bool a = true, b = true;
        for (int i = 0; i < 11; i++) { if (m(i) != P1[i]) a = false; if (m(i) != P1[10 - i]) b = false; }
        return a || b;
    }

    public string Svg(int borda = 4)
    {
        var sb = new StringBuilder();
        int t = Tamanho + borda * 2;
        sb.Append($"<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 {t} {t}\" shape-rendering=\"crispEdges\"><rect width=\"{t}\" height=\"{t}\" fill=\"#fff\"/><path fill=\"#05070c\" d=\"");
        for (int y = 0; y < Tamanho; y++)
            for (int x = 0; x < Tamanho; x++)
                if (Modulos[y, x]) sb.Append($"M{x + borda},{y + borda}h1v1h-1z");
        sb.Append("\"/></svg>");
        return sb.ToString();
    }
}
