package br.robinbug.pontegamer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.VpnService;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;

import com.wireguard.android.backend.GoBackend;
import com.wireguard.android.backend.Statistics;
import com.wireguard.android.backend.Tunnel;
import com.wireguard.config.Config;
import com.wireguard.crypto.Key;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Mantém a ponte: túnel WireGuard (GoBackend, dentro do próprio app) com rota SÓ para o IP local
 * do PC e o IP do PC no túnel. Todo o resto do celular segue pela conexão normal.
 *
 * Conexão: tenta os endereços do PC em ordem (último que funcionou, DDNS, IPv6, IPv4 público, IP de
 * casa se estiver no Wi-Fi, retransmissor) e fica no primeiro que fizer handshake.
 * Durante o uso não reconfigura o túnel (isso recriaria a interface e derrubaria o streaming):
 * a troca Wi-Fi ↔ 4G fica com o roaming do próprio WireGuard. Só reconecta se o PC parar de
 * responder por 12 s, ou se o endereço em uso era o da rede de casa e o celular saiu do Wi-Fi.
 */
public class PonteService extends Service {
    static final String LIGAR = "ligar", DESLIGAR = "desligar";
    private static final String CANAL = "ponte";
    private static final int NOTIF = 1;

    /** Estado para a tela (só leitura fora do serviço). */
    static final class Estado {
        volatile boolean ligada;
        volatile String fase = "desligada";      // desligada, conectando, conectada, inacessivel, erro
        volatile String detalhe = "";
        volatile String endpointTipo = "", endpointHost = "";
        volatile boolean relay;
        volatile long handshakeMs;
        volatile String rede = "";
        volatile long rx, tx;
        volatile double rxMbps;
        volatile Sonda sonda;
    }

    static final Estado estado = new Estado();
    static final List<Runnable> ouvintes = new CopyOnWriteArrayList<>();
    private static GoBackend backend;
    private static final Tunnel TUNEL = new Tunnel() {
        @Override public String getName() { return "pontegamer"; }
        @Override public void onStateChange(State s) { }
    };

    private Thread trabalho;
    private volatile boolean parar;
    private volatile boolean redeMudou;
    private volatile boolean noWifi;
    private volatile boolean temIpv6;
    private ConnectivityManager.NetworkCallback cbRede;
    private Dados dados;
    private volatile String lanAplicado = "";
    private volatile int mtuAplicado;

    static GoBackend backend(Context c) {
        synchronized (PonteService.class) {
            if (backend == null) backend = new GoBackend(c.getApplicationContext());
            return backend;
        }
    }

    static void avisar() { for (Runnable r : ouvintes) r.run(); }

    @Override
    public void onCreate() {
        super.onCreate();
        dados = new Dados(this);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CANAL, "Ponte ativa", NotificationManager.IMPORTANCE_LOW));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String acao = intent == null ? LIGAR : intent.getAction();
        if (DESLIGAR.equals(acao)) {
            desligar();
            return START_NOT_STICKY;
        }
        Notification n = notificacao("Conectando ao PC…");
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(NOTIF, n);
        if (trabalho == null || !trabalho.isAlive()) {
            parar = false;
            estado.ligada = true;
            vigiarRede();
            trabalho = new Thread(this::laco, "ponte");
            trabalho.start();
        }
        return START_STICKY;
    }

    private void desligar() {
        parar = true;
        estado.ligada = false;
        if (trabalho != null) trabalho.interrupt();
        new Thread(() -> {
            try { if (trabalho != null) trabalho.join(3000); } catch (InterruptedException ignored) { }
            derrubarTunel();
            estado.fase = "desligada";
            estado.detalhe = "";
            avisar();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }).start();
    }

    @Override
    public void onDestroy() {
        if (cbRede != null) {
            try { getSystemService(ConnectivityManager.class).unregisterNetworkCallback(cbRede); } catch (Exception ignored) { }
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }

    // ---------------------------------------------------------------- laço principal

    private void laco() {
        int espera = 5;
        for (int i = 0; i < 10 && caps.isEmpty(); i++) dormir(100); // primeiras informações de rede
        while (!parar) {
            if (conectar()) {
                espera = 5;
                acompanhar();          // volta quando precisar reconectar
            } else if (!parar) {
                estado.fase = "inacessivel";
                avisar();
                notificar("PC inacessível · tentando de novo em " + espera + " s");
                dormir(espera * 1000L);
                espera = Math.min(espera * 2, 30);
            }
        }
    }

    private boolean conectar() {
        estado.fase = "conectando";
        List<JSONObject> eps = ordenarEndpoints();
        if (eps.isEmpty()) {
            estado.detalhe = "Nenhum endereço do PC para tentar. Pareie de novo em casa.";
            return false;
        }
        StringBuilder relato = new StringBuilder();
        for (JSONObject ep : eps) {
            if (parar) return false;
            String tipo = ep.optString("tipo"), host = ep.optString("host");
            int porta = ep.optInt("porta", 51820);
            estado.endpointTipo = tipo;
            estado.endpointHost = host;
            estado.detalhe = "Tentando " + nomeTipo(tipo) + " (" + host + ")…";
            avisar();
            notificar("Conectando: " + nomeTipo(tipo));
            try {
                long inicio = System.currentTimeMillis();
                aplicar(host, porta);
                if (esperarHandshake(inicio, tipo.equals("lan") ? 5000 : 9000)) {
                    dados.ultimoEndpoint(tipo + "|" + host);
                    estado.relay = tipo.equals("relay");
                    return true;
                }
                relato.append("• ").append(nomeTipo(tipo)).append(" ").append(host).append(": sem resposta\n");
            } catch (Exception e) {
                relato.append("• ").append(nomeTipo(tipo)).append(": ").append(e.getMessage()).append('\n');
            }
        }
        estado.detalhe = "Nenhum endereço respondeu:\n" + relato
                + "Confira: Ponte Gamer aberta no PC, porta UDP aberta no roteador (ou IPv6), e se a internet de casa não está em CGNAT.";
        derrubarTunel();
        return false;
    }

    private List<JSONObject> ordenarEndpoints() {
        JSONArray a = dados.endpoints();
        List<JSONObject> lista = new ArrayList<>();
        String ultimo = dados.ultimoEndpoint();
        for (int i = 0; i < a.length(); i++) {
            JSONObject e = a.optJSONObject(i);
            if (e == null) continue;
            String tipo = e.optString("tipo");
            if (tipo.equals("lan") && !noWifi) continue;              // IP de casa não existe no 4G
            if (tipo.equals("ipv6") && !temIpv6) continue;            // celular sem IPv6 nesta rede
            lista.add(e);
        }
        // No Wi-Fi, o IP de casa primeiro (se for o Wi-Fi de casa, é o caminho mais curto).
        lista.sort((x, y) -> Integer.compare(peso(x, ultimo), peso(y, ultimo)));
        return lista;
    }

    private int peso(JSONObject e, String ultimo) {
        String tipo = e.optString("tipo");
        if (tipo.equals("lan")) return 0;
        if ((tipo + "|" + e.optString("host")).equals(ultimo)) return 1;
        switch (tipo) {
            case "dns": return 2;
            case "ipv6": return 3;
            case "ipv4": return 4;
            case "relay": return 9;
            default: return 5;
        }
    }

    private void aplicar(String host, int porta) throws Exception {
        String ep = host.contains(":") ? "[" + host + "]:" + porta : host + ":" + porta;
        String lan = dados.lanIp();
        lanAplicado = lan;
        mtuAplicado = dados.mtu();
        StringBuilder permitidos = new StringBuilder(dados.tunPc()).append("/32");
        if (!lan.isEmpty() && !lan.equals(dados.tunPc())) permitidos.append(", ").append(lan).append("/32");
        String cfg = "[Interface]\n"
                + "PrivateKey = " + dados.chavePrivada().toBase64() + "\n"
                + "Address = " + dados.tunCel() + "/32\n"
                + "MTU = " + dados.mtu() + "\n"
                + "\n[Peer]\n"
                + "PublicKey = " + dados.pcPub() + "\n"
                + "AllowedIPs = " + permitidos + "\n"
                + "Endpoint = " + ep + "\n"
                + "PersistentKeepalive = 25\n";
        Config c = Config.parse(new ByteArrayInputStream(cfg.getBytes(StandardCharsets.UTF_8)));
        if (VpnService.prepare(this) != null) throw new Exception("Permissão de VPN não concedida. Abra a Ponte Gamer e toque em Ativar.");
        pararSonda();
        backend(this).setState(TUNEL, Tunnel.State.UP, c);
        Sonda s = new Sonda(InetAddress.getByName(dados.tunPc()), dados.portaSonda());
        s.iniciar();
        estado.sonda = s;
    }

    private boolean esperarHandshake(long desde, long limiteMs) {
        long fim = SystemClock.elapsedRealtime() + limiteMs;
        while (!parar && SystemClock.elapsedRealtime() < fim) {
            long hs = handshake();
            Sonda s = estado.sonda;
            if (hs >= desde - 1000 || (s != null && s.respondendo())) {
                estado.handshakeMs = hs;
                return true;
            }
            dormir(300);
        }
        return false;
    }

    private long handshake() {
        try {
            Statistics st = backend(this).getStatistics(TUNEL);
            Statistics.PeerStats p = st.peer(Key.fromBase64(dados.pcPub()));
            if (p == null) return 0;
            estado.rx = p.rxBytes();
            estado.tx = p.txBytes();
            return p.latestHandshakeEpochMillis();
        } catch (Exception e) {
            return 0;
        }
    }

    /** Conectado: atualiza medidas a cada segundo e decide se precisa reconectar. */
    private void acompanhar() {
        estado.fase = "conectada";
        estado.detalhe = "";
        redeMudou = false;
        long rxAnt = estado.rx, tAnt = SystemClock.elapsedRealtime();
        long semResposta = 0;
        while (!parar) {
            dormir(1000);
            long hs = handshake();
            if (hs > 0) estado.handshakeMs = hs;
            long agora = SystemClock.elapsedRealtime();
            double mbps = (estado.rx - rxAnt) * 8.0 / 1e6 / Math.max(0.001, (agora - tAnt) / 1000.0);
            rxAnt = estado.rx; tAnt = agora;
            estado.rxMbps = mbps;
            Sonda s = estado.sonda;
            if (s != null) {
                s.comCarga = mbps > 1.0;
                JSONObject pc = s.estadoPc;
                if (pc != null) {
                    dados.atualizarDoPc(pc.optString("lanIp", null), pc.optJSONArray("endpoints"), pc.optInt("mtu", 0));
                    estado.relay = pc.optBoolean("relay", estado.relay);
                }
            }
            boolean ok = s != null && s.respondendo();
            semResposta = ok ? 0 : semResposta + 1;
            estado.fase = ok ? "conectada" : "conectando";
            estado.detalhe = ok ? "" : "Sem resposta do PC há " + semResposta + " s (o WireGuard tenta se recuperar sozinho)…";
            avisar();
            notificar(ok ? textoNotif(s) : "Sem resposta do PC · " + semResposta + " s");

            boolean saiuDeCasa = "lan".equals(estado.endpointTipo) && !noWifi;
            // O IP local do PC mudou (DHCP) ou o MTU foi trocado no painel: refaz a rota do túnel.
            boolean pcMudou = !dados.lanIp().equals(lanAplicado) || dados.mtu() != mtuAplicado;
            if (saiuDeCasa || pcMudou || semResposta >= 12) {
                estado.detalhe = saiuDeCasa ? "Saiu do Wi-Fi de casa: trocando para o endereço de internet…"
                        : pcMudou ? "O IP local do PC mudou para " + dados.lanIp() + ": atualizando a rota…" : "Reconectando…";
                avisar();
                return;
            }
        }
    }

    private String textoNotif(Sonda s) {
        double[] r = s.rtt(false);
        if (r == null) r = s.rtt(true);
        double perda = s.perda();
        return (estado.relay ? "Retransmitida" : "Direta") + " · IP " + dados.lanIp()
                + (r != null ? String.format(Locale.ROOT, " · %.0f ms", r[0]) : "")
                + (perda >= 0 ? String.format(Locale.ROOT, " · perda %.0f%%", perda) : "");
    }

    private void derrubarTunel() {
        pararSonda();
        try { backend(this).setState(TUNEL, Tunnel.State.DOWN, null); } catch (Exception ignored) { }
    }

    private void pararSonda() {
        Sonda s = estado.sonda;
        estado.sonda = null;
        if (s != null) s.parar();
    }

    // ---------------------------------------------------------------- rede do celular

    // Redes físicas (sem VPN) disponíveis agora. Com a VPN da ponte no ar, a "rede padrão" do app passa a
    // ser a própria VPN, então acompanhamos as redes de verdade: se há Wi-Fi, o Android usa o Wi-Fi.
    private final java.util.Map<Network, NetworkCapabilities> caps = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<Network, LinkProperties> links = new java.util.concurrent.ConcurrentHashMap<>();

    private void vigiarRede() {
        if (cbRede != null) return;
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        cbRede = new ConnectivityManager.NetworkCallback() {
            @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) { caps.put(n, c); recalcularRede(); }
            @Override public void onLinkPropertiesChanged(Network n, LinkProperties lp) { links.put(n, lp); recalcularRede(); }
            @Override public void onLost(Network n) { caps.remove(n); links.remove(n); recalcularRede(); }
        };
        android.net.NetworkRequest pedido = new android.net.NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build();
        cm.registerNetworkCallback(pedido, cbRede);
    }

    private void recalcularRede() {
        // Como o Android escolhe: rede validada (com internet de verdade) primeiro; entre elas, Wi-Fi.
        Network escolhida = null;
        boolean wifi = false;
        int melhor = -1;
        for (java.util.Map.Entry<Network, NetworkCapabilities> e : caps.entrySet()) {
            NetworkCapabilities c = e.getValue();
            boolean w = c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
            int nota = (c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ? 2 : 0) + (w ? 1 : 0);
            if (nota > melhor) { melhor = nota; escolhida = e.getKey(); wifi = w; }
        }
        if (escolhida == null) { estado.rede = "sem rede"; avisar(); return; }
        if (wifi != noWifi) redeMudou = true;
        noWifi = wifi;
        boolean v6 = false;
        LinkProperties lp = links.get(escolhida);
        if (lp != null) for (LinkAddress la : lp.getLinkAddresses()) {
            InetAddress a = la.getAddress();
            if (a instanceof Inet6Address && !a.isLinkLocalAddress() && !a.isSiteLocalAddress() && (a.getAddress()[0] & 0xE0) == 0x20) v6 = true;
        }
        temIpv6 = v6;
        NetworkCapabilities c = caps.get(escolhida);
        estado.rede = (wifi ? "Wi-Fi" : c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "Dados móveis" : "Outra") + (v6 ? " · IPv6" : "");
        avisar();
    }

    // ---------------------------------------------------------------- notificação

    private Notification notificacao(String texto) {
        Intent abrir = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, abrir, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Intent off = new Intent(this, PonteService.class).setAction(DESLIGAR);
        PendingIntent po = PendingIntent.getService(this, 1, off, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CANAL)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("Ponte Gamer")
                .setContentText(texto)
                .setOngoing(true)
                .setContentIntent(pi)
                .addAction(new Notification.Action.Builder(null, "Desativar", po).build())
                .build();
    }

    private String ultimoTexto = "";
    private void notificar(String t) {
        if (t.equals(ultimoTexto) || parar) return;
        ultimoTexto = t;
        getSystemService(NotificationManager.class).notify(NOTIF, notificacao(t));
    }

    static String nomeTipo(String t) {
        switch (t) {
            case "lan": return "rede de casa";
            case "dns": return "nome fixo (DDNS)";
            case "ipv6": return "IPv6";
            case "ipv4": return "IPv4 público";
            case "relay": return "retransmissor";
            default: return t;
        }
    }

    private void dormir(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }
}
