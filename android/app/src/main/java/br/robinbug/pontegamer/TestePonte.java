package br.robinbug.pontegamer;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Teste da ponte com o "transmissor de teste" do PC, imitando o padrão de rede do app de streaming:
 * TCP no IP local do PC, porta UDP de vídeo negociada pelo TCP, UDP de controle saindo de OUTRA
 * porta do celular (o PC confere que a origem é o mesmo IP do TCP) e vídeo do PC para a porta
 * negociada. Mede a latência do controle com a linha parada e com "vídeo" chegando.
 */
final class TestePonte {
    static final int TAM_VIDEO = 1197; // carga de um pacote de vídeo do streaming (cabeçalho 17 + 1180)

    static String rodar(String lanIp, int portaTcp, String tunCel, int mbps, Consumer<String> progresso) {
        StringBuilder r = new StringBuilder();
        DatagramSocket midia = null, entrada = null;
        try (Socket tcp = new Socket()) {
            InetAddress pc = InetAddress.getByName(lanIp);
            midia = new DatagramSocket();
            midia.setReceiveBufferSize(4 * 1024 * 1024);
            midia.setSoTimeout(200);
            int portaMidia = midia.getLocalPort();

            progresso.accept("TCP: conectando em " + lanIp + ":" + portaTcp + "…");
            long t0 = System.nanoTime();
            tcp.connect(new InetSocketAddress(pc, portaTcp), 5000);
            tcp.setTcpNoDelay(true);
            tcp.setSoTimeout(15000);
            double tcpMs = (System.nanoTime() - t0) / 1e6;
            OutputStream out = tcp.getOutputStream();
            BufferedReader in = new BufferedReader(new InputStreamReader(tcp.getInputStream(), StandardCharsets.UTF_8));
            out.write((new JSONObject().put("t", "ola").put("porta", portaMidia) + "\n").getBytes(StandardCharsets.UTF_8));
            JSONObject ok = new JSONObject(in.readLine());
            String visto = ok.optString("ip_visto");
            int portaEntrada = ok.optInt("porta_entrada", portaTcp + 1);
            r.append(String.format(Locale.ROOT, "✔ TCP %s:%d conectou em %.0f ms%n", lanIp, portaTcp, tcpMs));
            r.append(visto.equals(tunCel)
                    ? "✔ O PC viu o celular como " + visto + " (pelo túnel)\n"
                    : "⚠ O PC viu o celular como " + visto + " (esperado " + tunCel + ")\n");

            // RTT do próprio TCP (canal de controle do streaming usa TCP)
            List<Double> rttTcp = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                long t = System.nanoTime();
                out.write((new JSONObject().put("t", "ping").put("ts", t) + "\n").getBytes(StandardCharsets.UTF_8));
                in.readLine();
                rttTcp.add((System.nanoTime() - t) / 1e6);
            }
            r.append(String.format(Locale.ROOT, "✔ TCP ida e volta: %.0f ms (mediana)%n", mediana(rttTcp)));

            entrada = new DatagramSocket();
            Receptor rec = new Receptor(midia);
            Thread trec = new Thread(rec, "teste-rec");
            trec.start();

            progresso.accept("UDP: medindo o controle com a linha parada…");
            Fase parada = pings(entrada, pc, portaEntrada, rec, 3000);
            if (parada.respondidos == 0) {
                r.append("✘ UDP: nenhum pacote de controle voltou pela porta de vídeo negociada (" + portaMidia + ").\n");
                rec.parar = true;
                trec.join(1000);
                return r.toString();
            }
            r.append(String.format(Locale.ROOT, "✔ UDP controle → PC (porta %d) e PC → porta negociada (%d): %d/%d voltaram%n",
                    portaEntrada, portaMidia, parada.respondidos, parada.enviados));
            r.append(String.format(Locale.ROOT, "   latência parada: mediana %.0f ms · p95 %.0f ms%n", parada.p50, parada.p95));

            progresso.accept("Vídeo simulado: " + mbps + " Mbit/s por 5 s, medindo o controle junto…");
            rec.zerarVideo();
            out.write((new JSONObject().put("t", "carga").put("mbps", mbps).put("seg", 5).put("tam", TAM_VIDEO) + "\n").getBytes(StandardCharsets.UTF_8));
            Fase carga = pings(entrada, pc, portaEntrada, rec, 5000);
            JSONObject fim = null;
            String linha;
            while ((linha = in.readLine()) != null) {
                JSONObject m = new JSONObject(linha);
                if ("fim_carga".equals(m.optString("t"))) { fim = m; break; }
            }
            Thread.sleep(400); // últimos pacotes em trânsito
            rec.parar = true;
            trec.join(1000);
            long enviados = fim == null ? 0 : fim.optLong("enviados");
            long recebidos = rec.videoRecebidos;
            double perdaVideo = enviados == 0 ? 100 : 100.0 * Math.max(0, enviados - recebidos) / enviados;
            double mbpsRecebido = recebidos * (TAM_VIDEO + 28) * 8 / 5.0 / 1e6;
            r.append(String.format(Locale.ROOT, "%s Vídeo: %d/%d pacotes de %d bytes (%.1f Mbit/s recebidos, perda %.1f%%)%n",
                    perdaVideo < 2 ? "✔" : "⚠", recebidos, enviados, TAM_VIDEO, mbpsRecebido, perdaVideo));
            r.append(String.format(Locale.ROOT, "   latência do controle com vídeo: mediana %.0f ms · p95 %.0f ms (%d/%d voltaram)%n",
                    carga.p50, carga.p95, carga.respondidos, carga.enviados));
            double piora = carga.p50 - parada.p50;
            if (piora > 30)
                r.append(String.format(Locale.ROOT, "⚠ O vídeo aumentou a latência em %.0f ms: fila na rede (bufferbloat). Baixe a taxa de bits no app de streaming.%n", piora));
            else
                r.append(String.format(Locale.ROOT, "✔ O vídeo quase não atrasa o controle (+%.0f ms).%n", Math.max(0, piora)));
            if (perdaVideo >= 2)
                r.append("   Perda no vídeo: aumente a proteção (FEC) ou baixe a taxa de bits no app de streaming.\n");
            return r.toString();
        } catch (Exception e) {
            String m = e.getMessage() == null ? e.toString() : e.getMessage();
            if (m.contains("ECONNREFUSED") || m.contains("refused") || m.contains("timed out") || m.contains("timeout"))
                m += "\nA ponte está ativa? O teste usa o IP local do PC pelo túnel.";
            return r + "✘ " + m;
        } finally {
            if (midia != null) midia.close();
            if (entrada != null) entrada.close();
        }
    }

    static final class Fase { int enviados, respondidos; double p50, p95; }

    /** Pacotes de "controle" a cada 20 ms (≈ ritmo de um joystick), do socket de entrada para o PC. */
    private static Fase pings(DatagramSocket s, InetAddress pc, int porta, Receptor rec, long duracaoMs) throws Exception {
        Fase f = new Fase();
        byte[] b = new byte[20];
        rec.zerarPings();
        long fim = System.currentTimeMillis() + duracaoMs;
        int seq = 0;
        while (System.currentTimeMillis() < fim) {
            ByteBuffer bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
            bb.put((byte) 'P').put((byte) 'G').put((byte) 'C').put((byte) '1').putInt(seq++).putLong(System.nanoTime());
            s.send(new DatagramPacket(b, b.length, pc, porta));
            f.enviados++;
            Thread.sleep(20);
        }
        Thread.sleep(500);
        List<Double> l = rec.rtts();
        f.respondidos = l.size();
        if (!l.isEmpty()) {
            Collections.sort(l);
            f.p50 = l.get(l.size() / 2);
            f.p95 = l.get(Math.min(l.size() - 1, (int) Math.ceil(l.size() * 0.95) - 1));
        }
        return f;
    }

    private static double mediana(List<Double> l) {
        List<Double> c = new ArrayList<>(l);
        Collections.sort(c);
        return c.isEmpty() ? 0 : c.get(c.size() / 2);
    }

    /** Recebe na porta negociada: ecos do controle ("PGC2") e vídeo ("PGV1"). */
    static final class Receptor implements Runnable {
        final DatagramSocket s;
        volatile boolean parar;
        volatile long videoRecebidos;
        private final List<Double> rtts = new ArrayList<>();
        private final java.util.BitSet vistos = new java.util.BitSet();

        Receptor(DatagramSocket s) { this.s = s; }

        synchronized void zerarPings() { rtts.clear(); }
        synchronized List<Double> rtts() { return new ArrayList<>(rtts); }
        synchronized void zerarVideo() { videoRecebidos = 0; vistos.clear(); }

        @Override public void run() {
            byte[] b = new byte[2048];
            DatagramPacket p = new DatagramPacket(b, b.length);
            while (!parar) {
                try {
                    p.setLength(b.length);
                    s.receive(p);
                    long agora = System.nanoTime();
                    if (b[0] != 'P' || b[1] != 'G') continue;
                    if (b[2] == 'C' && b[3] == '2' && p.getLength() >= 16) {
                        long t = ByteBuffer.wrap(b, 8, 8).order(ByteOrder.LITTLE_ENDIAN).getLong();
                        synchronized (this) { rtts.add((agora - t) / 1e6); }
                    } else if (b[2] == 'V' && b[3] == '1' && p.getLength() >= 8) {
                        int seq = ByteBuffer.wrap(b, 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
                        synchronized (this) {
                            if (seq >= 0 && !vistos.get(seq)) { vistos.set(seq); videoRecebidos++; }
                        }
                    }
                } catch (java.net.SocketTimeoutException ignored) {
                } catch (Exception e) {
                    return;
                }
            }
        }
    }
}
