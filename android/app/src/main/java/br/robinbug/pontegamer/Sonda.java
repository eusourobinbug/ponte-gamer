package br.robinbug.pontegamer;

import org.json.JSONObject;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Mede latência e perda pelo túnel: 4 pacotes pequenos por segundo para o IP do PC dentro do túnel
 * (porta 47802). Separa as medidas de quando o vídeo está chegando (tráfego > 1 Mbit/s) das de
 * quando a linha está parada, para mostrar se o vídeo atrasa os comandos.
 */
final class Sonda {
    static final int INTERVALO_MS = 250;
    private static final int JANELA = 40;          // 10 s
    private static final int ANEL = 1024;

    private final InetAddress pc;
    private final int porta;
    private DatagramSocket sock;
    private volatile boolean rodando;
    private final long[] enviadoEm = new long[ANEL];
    private final boolean[] respondido = new boolean[ANEL];
    private int seq;
    private final List<Double> rttOcioso = new ArrayList<>(), rttCarga = new ArrayList<>();
    volatile boolean comCarga;                     // definido pelo serviço a partir dos bytes recebidos
    volatile long ultimaResposta;                  // System.nanoTime() da última resposta
    volatile JSONObject estadoPc;                  // resposta do PGS1
    volatile long estadoPcEm;

    Sonda(InetAddress pc, int porta) {
        this.pc = pc;
        this.porta = porta;
    }

    void iniciar() throws Exception {
        sock = new DatagramSocket();
        sock.setSoTimeout(500);
        rodando = true;
        Thread env = new Thread(this::enviar, "sonda-envio");
        Thread rec = new Thread(this::receber, "sonda-recepcao");
        env.setDaemon(true); rec.setDaemon(true);
        env.start(); rec.start();
    }

    void parar() {
        rodando = false;
        if (sock != null) sock.close();
    }

    private void enviar() {
        byte[] b = new byte[32];
        byte[] status = "PGS1".getBytes(StandardCharsets.US_ASCII);
        int n = 0;
        while (rodando) {
            try {
                int s;
                synchronized (this) {
                    s = seq++;
                    enviadoEm[s % ANEL] = System.nanoTime();
                    respondido[s % ANEL] = false;
                }
                ByteBuffer bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
                bb.put((byte) 'P').put((byte) 'G').put((byte) 'E').put((byte) '1');
                bb.putInt(s).putLong(System.nanoTime());
                sock.send(new DatagramPacket(b, b.length, pc, porta));
                if (n++ % 12 == 0) sock.send(new DatagramPacket(status, status.length, pc, porta));
            } catch (Exception ignored) { }
            try { Thread.sleep(INTERVALO_MS); } catch (InterruptedException e) { return; }
        }
    }

    private void receber() {
        byte[] b = new byte[4096];
        DatagramPacket p = new DatagramPacket(b, b.length);
        while (rodando) {
            try {
                p.setLength(b.length);
                sock.receive(p);
                long agora = System.nanoTime();
                if (p.getLength() >= 16 && b[0] == 'P' && b[1] == 'G' && b[2] == 'R' && b[3] == '1') {
                    ByteBuffer bb = ByteBuffer.wrap(b, 4, 12).order(ByteOrder.LITTLE_ENDIAN);
                    int s = bb.getInt();
                    long t = bb.getLong();
                    double rtt = (agora - t) / 1e6;
                    synchronized (this) {
                        if (s >= 0 && s > seq - ANEL && enviadoEm[s % ANEL] != 0) respondido[s % ANEL] = true;
                        List<Double> l = comCarga ? rttCarga : rttOcioso;
                        l.add(rtt);
                        if (l.size() > JANELA) l.remove(0);
                    }
                    ultimaResposta = agora;
                } else if (p.getLength() > 4 && b[0] == 'P' && b[1] == 'G' && b[2] == 'T' && b[3] == '1') {
                    estadoPc = new JSONObject(new String(b, 4, p.getLength() - 4, StandardCharsets.UTF_8));
                    estadoPcEm = agora;
                    ultimaResposta = agora;
                }
            } catch (java.net.SocketTimeoutException ignored) {
            } catch (Exception e) {
                if (!rodando) return;
            }
        }
    }

    /** Perda nos últimos ~10 s, contando só pacotes enviados há mais de 1 s (os outros ainda podem chegar). */
    synchronized double perda() {
        long agora = System.nanoTime();
        int env = 0, resp = 0;
        for (int i = Math.max(0, seq - JANELA - 4); i < seq; i++) {
            long t = enviadoEm[i % ANEL];
            if (t == 0 || agora - t < 1_000_000_000L) continue;
            env++;
            if (respondido[i % ANEL]) resp++;
        }
        return env == 0 ? -1 : 100.0 * (env - resp) / env;
    }

    synchronized double[] rtt(boolean carga) {
        List<Double> l = new ArrayList<>(carga ? rttCarga : rttOcioso);
        if (l.isEmpty()) return null;
        Collections.sort(l);
        return new double[]{l.get(l.size() / 2), l.get(Math.min(l.size() - 1, (int) Math.ceil(l.size() * 0.95) - 1)), l.size()};
    }

    boolean respondendo() {
        return ultimaResposta != 0 && System.nanoTime() - ultimaResposta < 3_000_000_000L;
    }

    /**
     * Teste de MTU: manda pacotes com o tamanho total (IP) pedido e vê quantos voltam. A resposta tem o
     * mesmo tamanho, então testa os dois sentidos. Usa um socket separado para não misturar com a sonda.
     */
    static String testeMtu(InetAddress pc, int porta, int mtuTunel) {
        int[] tamanhos = {576, 1000, 1200, 1225, mtuTunel};
        StringBuilder sb = new StringBuilder();
        boolean falhouGrande = false, okPequeno = false;
        try (DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(300);
            for (int total : tamanhos) {
                int carga = total - 28;
                byte[] b = new byte[carga];
                b[0] = 'P'; b[1] = 'G'; b[2] = 'E'; b[3] = '1';
                int voltou = 0;
                for (int i = 0; i < 10; i++) {
                    ByteBuffer.wrap(b, 4, 12).order(ByteOrder.LITTLE_ENDIAN).putInt(900000 + i).putLong(System.nanoTime());
                    s.send(new DatagramPacket(b, b.length, pc, porta));
                    byte[] r = new byte[2048];
                    DatagramPacket p = new DatagramPacket(r, r.length);
                    long fim = System.currentTimeMillis() + 300;
                    while (System.currentTimeMillis() < fim) {
                        try {
                            s.receive(p);
                            if (p.getLength() == carga && r[2] == 'R') { voltou++; break; }
                        } catch (java.net.SocketTimeoutException e) { break; }
                    }
                }
                sb.append(String.format(java.util.Locale.ROOT, "%5d bytes: %2d/10 voltaram%n", total, voltou));
                if (total <= 1000 && voltou >= 7) okPequeno = true;
                if (total >= 1200 && voltou <= 3) falhouGrande = true;
            }
        } catch (Exception e) {
            return "Erro no teste: " + e.getMessage();
        }
        if (!okPequeno) sb.append("\nO PC não respondeu nem aos pacotes pequenos: a ponte não está passando tráfego agora.");
        else if (falhouGrande) sb.append("\nPacotes grandes se perdem e os pequenos passam: problema de MTU no caminho. "
                + "Baixe o MTU do túnel no painel do PC (ex.: 1200) e pareie de novo.");
        else sb.append("\nSem problema de MTU: os pacotes do streaming (até 1225 bytes) passam inteiros.");
        return sb.toString();
    }
}
