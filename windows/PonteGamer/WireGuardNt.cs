using System.Buffers.Binary;
using System.ComponentModel;
using System.Net;
using System.Net.Sockets;
using System.Runtime.InteropServices;

namespace PonteGamer;

/// <summary>Um par (celular) como o driver WireGuard vê.</summary>
public class ParWg
{
    public byte[] ChavePublica;
    public List<(IPAddress ip, byte cidr)> IpsPermitidos = new();
    public ushort Keepalive;
    public IPEndPoint Endpoint;          // null = aprende sozinho quando o celular falar (roaming)
    // só leitura (vem do driver)
    public ulong Tx, Rx;
    public DateTime? UltimoHandshake;
}

/// <summary>
/// Interface mínima com o wireguard-nt (wireguard.dll, driver de kernel oficial do WireGuard para
/// Windows, assinado pela WireGuard LLC). Os structs são montados à mão, com os offsets do
/// wireguard.h (ALIGNED(8)): interface 80 bytes, peer 136 bytes, allowed IP 24 bytes.
/// </summary>
public sealed class AdaptadorWg : IDisposable
{
    const string Dll = "wireguard.dll";
    [DllImport(Dll, CharSet = CharSet.Unicode, SetLastError = true)] static extern IntPtr WireGuardCreateAdapter(string name, string tunnelType, ref Guid guid);
    [DllImport(Dll, CharSet = CharSet.Unicode, SetLastError = true)] static extern IntPtr WireGuardOpenAdapter(string name);
    [DllImport(Dll, SetLastError = true)] static extern void WireGuardCloseAdapter(IntPtr adapter);
    [DllImport(Dll, SetLastError = true)] static extern void WireGuardGetAdapterLUID(IntPtr adapter, out ulong luid);
    [DllImport(Dll, SetLastError = true)] static extern bool WireGuardSetAdapterState(IntPtr adapter, int state);
    [DllImport(Dll, SetLastError = true)] static extern bool WireGuardSetConfiguration(IntPtr adapter, byte[] config, uint bytes);
    [DllImport(Dll, SetLastError = true)] static extern bool WireGuardGetConfiguration(IntPtr adapter, byte[] config, ref uint bytes);
    [DllImport(Dll, SetLastError = true)] static extern uint WireGuardGetRunningDriverVersion();

    [DllImport("iphlpapi.dll")] static extern int ConvertInterfaceLuidToIndex(ref ulong luid, out uint index);

    const int TAM_INTERFACE = 80, TAM_PEER = 136, TAM_IP = 24;
    const int IF_PUBLIC = 1, IF_PRIVATE = 2, IF_PORT = 4, IF_REPLACE_PEERS = 8;
    const int PEER_PUB = 1, PEER_KEEPALIVE = 4, PEER_ENDPOINT = 8, PEER_REPLACE_IPS = 32;

    IntPtr h;
    public string Nome { get; }
    public uint IndiceInterface { get; private set; }

    public AdaptadorWg(string nome, Guid guid)
    {
        Nome = nome;
        h = WireGuardCreateAdapter(nome, "PonteGamer", ref guid);
        if (h == IntPtr.Zero)
        {
            int erro = Marshal.GetLastWin32Error();
            h = WireGuardOpenAdapter(nome); // sobrou de uma execução que fechou de repente
            if (h == IntPtr.Zero) throw new Win32Exception(erro, "Não foi possível criar o adaptador WireGuard: " + new Win32Exception(erro).Message);
        }
        WireGuardGetAdapterLUID(h, out ulong luid);
        if (ConvertInterfaceLuidToIndex(ref luid, out uint idx) == 0) IndiceInterface = idx;
    }

    public static uint VersaoDriver() { try { return WireGuardGetRunningDriverVersion(); } catch { return 0; } }

    public void Ligar(bool ligado)
    {
        if (!WireGuardSetAdapterState(h, ligado ? 1 : 0)) throw new Win32Exception(Marshal.GetLastWin32Error());
    }

    public void Configurar(byte[] chavePrivada, ushort porta, IList<ParWg> pares)
    {
        int tam = TAM_INTERFACE + pares.Sum(p => TAM_PEER + TAM_IP * p.IpsPermitidos.Count);
        var b = new byte[tam];
        BinaryPrimitives.WriteInt32LittleEndian(b.AsSpan(0), IF_PRIVATE | IF_PORT | IF_REPLACE_PEERS);
        BinaryPrimitives.WriteUInt16LittleEndian(b.AsSpan(4), porta);
        chavePrivada.CopyTo(b, 6);
        BinaryPrimitives.WriteUInt32LittleEndian(b.AsSpan(72), (uint)pares.Count);
        int o = TAM_INTERFACE;
        foreach (var p in pares)
        {
            int flags = PEER_PUB | PEER_REPLACE_IPS | PEER_KEEPALIVE;
            if (p.Endpoint != null) flags |= PEER_ENDPOINT;
            BinaryPrimitives.WriteInt32LittleEndian(b.AsSpan(o), flags);
            p.ChavePublica.CopyTo(b, o + 8);
            BinaryPrimitives.WriteUInt16LittleEndian(b.AsSpan(o + 72), p.Keepalive);
            if (p.Endpoint != null) EscreverSockaddr(b.AsSpan(o + 76, 28), p.Endpoint);
            BinaryPrimitives.WriteUInt32LittleEndian(b.AsSpan(o + 128), (uint)p.IpsPermitidos.Count);
            o += TAM_PEER;
            foreach (var (ip, cidr) in p.IpsPermitidos)
            {
                ip.GetAddressBytes().CopyTo(b, o);
                BinaryPrimitives.WriteUInt16LittleEndian(b.AsSpan(o + 16), (ushort)(ip.AddressFamily == AddressFamily.InterNetwork ? 2 : 23));
                b[o + 18] = cidr;
                o += TAM_IP;
            }
        }
        if (!WireGuardSetConfiguration(h, b, (uint)b.Length)) throw new Win32Exception(Marshal.GetLastWin32Error(), "WireGuardSetConfiguration falhou");
    }

    public List<ParWg> LerPares()
    {
        uint tam = 4096;
        byte[] b;
        while (true)
        {
            b = new byte[tam];
            if (WireGuardGetConfiguration(h, b, ref tam)) break;
            int erro = Marshal.GetLastWin32Error();
            if (erro != 234 /* ERROR_MORE_DATA */) throw new Win32Exception(erro);
        }
        var lista = new List<ParWg>();
        int n = (int)BinaryPrimitives.ReadUInt32LittleEndian(b.AsSpan(72));
        int o = TAM_INTERFACE;
        for (int i = 0; i < n; i++)
        {
            var p = new ParWg { ChavePublica = b.AsSpan(o + 8, 32).ToArray() };
            p.Keepalive = BinaryPrimitives.ReadUInt16LittleEndian(b.AsSpan(o + 72));
            p.Endpoint = LerSockaddr(b.AsSpan(o + 76, 28));
            p.Tx = BinaryPrimitives.ReadUInt64LittleEndian(b.AsSpan(o + 104));
            p.Rx = BinaryPrimitives.ReadUInt64LittleEndian(b.AsSpan(o + 112));
            long hs = (long)BinaryPrimitives.ReadUInt64LittleEndian(b.AsSpan(o + 120));
            if (hs > 0) p.UltimoHandshake = DateTime.FromFileTimeUtc(hs);
            int nIps = (int)BinaryPrimitives.ReadUInt32LittleEndian(b.AsSpan(o + 128));
            o += TAM_PEER;
            for (int j = 0; j < nIps; j++)
            {
                ushort fam = BinaryPrimitives.ReadUInt16LittleEndian(b.AsSpan(o + 16));
                var ip = new IPAddress(b.AsSpan(o, fam == 2 ? 4 : 16));
                p.IpsPermitidos.Add((ip, b[o + 18]));
                o += TAM_IP;
            }
            lista.Add(p);
        }
        return lista;
    }

    static void EscreverSockaddr(Span<byte> s, IPEndPoint ep)
    {
        if (ep.AddressFamily == AddressFamily.InterNetwork)
        {
            BinaryPrimitives.WriteUInt16LittleEndian(s, 2);
            BinaryPrimitives.WriteUInt16BigEndian(s[2..], (ushort)ep.Port);
            ep.Address.GetAddressBytes().CopyTo(s[4..]);
        }
        else
        {
            BinaryPrimitives.WriteUInt16LittleEndian(s, 23);
            BinaryPrimitives.WriteUInt16BigEndian(s[2..], (ushort)ep.Port);
            ep.Address.GetAddressBytes().CopyTo(s[8..]);
            BinaryPrimitives.WriteUInt32LittleEndian(s[24..], (uint)ep.Address.ScopeId);
        }
    }

    static IPEndPoint LerSockaddr(ReadOnlySpan<byte> s)
    {
        ushort fam = BinaryPrimitives.ReadUInt16LittleEndian(s);
        int porta = BinaryPrimitives.ReadUInt16BigEndian(s[2..]);
        if (fam == 2) return new IPEndPoint(new IPAddress(s.Slice(4, 4)), porta);
        if (fam == 23) return new IPEndPoint(new IPAddress(s.Slice(8, 16).ToArray(), BinaryPrimitives.ReadUInt32LittleEndian(s[24..])), porta);
        return null;
    }

    public void Dispose()
    {
        if (h != IntPtr.Zero) { WireGuardCloseAdapter(h); h = IntPtr.Zero; } // fechar remove o adaptador
    }
}
