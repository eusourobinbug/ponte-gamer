using System.Text;

namespace PonteGamer;

/// <summary>PonteGamer.exe --autoteste : confere as partes que não dependem do driver.</summary>
static class Autoteste
{
    public static int Rodar()
    {
        var sb = new StringBuilder();
        int falhas = 0;
        void Ok(string nome, bool cond) { sb.AppendLine((cond ? "OK    " : "FALHA ") + nome); if (!cond) falhas++; }
        byte[] Hex(string h) => Convert.FromHexString(h);

        // RFC 7748, seção 5.2 (vetores de multiplicação) e 6.1 (Diffie-Hellman)
        Ok("X25519 vetor 5.2 #1", Convert.ToHexString(X25519.Multiplicar(
            Hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4"),
            Hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c"))).ToLower()
            == "c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552");
        var alicePriv = Hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a");
        var bobPriv = Hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb");
        var alicePub = X25519.ChavePublica(alicePriv);
        var bobPub = X25519.ChavePublica(bobPriv);
        Ok("X25519 pública Alice", Convert.ToHexString(alicePub).ToLower() == "8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a");
        Ok("X25519 pública Bob", Convert.ToHexString(bobPub).ToLower() == "de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f");
        Ok("X25519 segredo comum", Convert.ToHexString(X25519.Multiplicar(alicePriv, bobPub)).ToLower() == "4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742");

        // QR: estrutura básica (o teste módulo a módulo contra a lib Python fica em Testes/)
        var q = Qr.Gerar("pontegamer://parear?h=192.168.0.10&p=47801&k=AAAAAAAAAAAAAAAAAAAAAA&pk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA");
        Ok($"QR versão {q.Versao} tamanho {q.Tamanho}", q.Tamanho == q.Versao * 4 + 17 && q.Modulos[0, 0] && !q.Modulos[7, 7]);

        // Normalização do código de pareamento
        Ok("Código normalizado", Pareamento.Normalizar("abcd-efgh") == "ABCDEFGH" && Pareamento.Normalizar(" 23 45-6789 ") == "23456789");

        File.WriteAllText(Path.Combine(AppContext.BaseDirectory, "autoteste.txt"), sb.ToString());
        return falhas;
    }

    /// <summary>Para comparar com outra implementação: cada linha da entrada é "máscara|texto".</summary>
    public static int QrDump(string entrada, string saida)
    {
        var sb = new StringBuilder();
        foreach (var linha in File.ReadAllLines(entrada))
        {
            int i = linha.IndexOf('|');
            var q = Qr.Gerar(linha[(i + 1)..], int.Parse(linha[..i]));
            sb.AppendLine($"# v{q.Versao} m{q.Mascara}");
            for (int y = 0; y < q.Tamanho; y++)
            {
                for (int x = 0; x < q.Tamanho; x++) sb.Append(q.Modulos[y, x] ? '1' : '0');
                sb.AppendLine();
            }
        }
        File.WriteAllText(saida, sb.ToString());
        return 0;
    }
}
