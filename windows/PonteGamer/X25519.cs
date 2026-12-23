using System.Numerics;
using System.Security.Cryptography;

namespace PonteGamer;

/// <summary>
/// Curve25519 (RFC 7748) para gerar as chaves do WireGuard. Só roda na criação das chaves,
/// então a versão simples com BigInteger (escada de Montgomery) basta. Testada com os vetores da RFC.
/// </summary>
public static class X25519
{
    static readonly BigInteger P = BigInteger.Pow(2, 255) - 19;
    static readonly BigInteger A24 = 121665;

    public static byte[] NovaChavePrivada()
    {
        var k = RandomNumberGenerator.GetBytes(32);
        k[0] &= 248; k[31] &= 127; k[31] |= 64;
        return k;
    }

    public static byte[] ChavePublica(byte[] privada)
    {
        var nove = new byte[32]; nove[0] = 9;
        return Multiplicar(privada, nove);
    }

    public static byte[] Multiplicar(byte[] escalar, byte[] u)
    {
        var k = (byte[])escalar.Clone();
        k[0] &= 248; k[31] &= 127; k[31] |= 64;
        var ub = (byte[])u.Clone();
        ub[31] &= 127;
        BigInteger kk = new BigInteger(k, isUnsigned: true, isBigEndian: false);
        BigInteger x1 = new BigInteger(ub, isUnsigned: true, isBigEndian: false) % P;
        BigInteger x2 = 1, z2 = 0, x3 = x1, z3 = 1;
        int swap = 0;
        for (int t = 254; t >= 0; t--)
        {
            int kt = (int)((kk >> t) & 1);
            swap ^= kt;
            if (swap == 1) { (x2, x3) = (x3, x2); (z2, z3) = (z3, z2); }
            swap = kt;
            BigInteger A = Mod(x2 + z2), AA = Mod(A * A), B = Mod(x2 - z2), BB = Mod(B * B);
            BigInteger E = Mod(AA - BB), C = Mod(x3 + z3), D = Mod(x3 - z3);
            BigInteger DA = Mod(D * A), CB = Mod(C * B);
            x3 = Mod((DA + CB) * (DA + CB));
            z3 = Mod(x1 * Mod((DA - CB) * (DA - CB)));
            x2 = Mod(AA * BB);
            z2 = Mod(E * (AA + A24 * E));
        }
        if (swap == 1) { (x2, x3) = (x3, x2); (z2, z3) = (z3, z2); }
        BigInteger r = Mod(x2 * BigInteger.ModPow(z2, P - 2, P));
        var saida = new byte[32];
        var b = r.ToByteArray(isUnsigned: true, isBigEndian: false);
        Array.Copy(b, saida, Math.Min(32, b.Length));
        return saida;
    }

    static BigInteger Mod(BigInteger x) { x %= P; return x.Sign < 0 ? x + P : x; }
}
