package br.robinbug.pontegamer;

import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Roda as classes REAIS do app Android (Pareamento, Sonda, TestePonte) num JVM de desktop contra o
 * componente Windows em modo --simular (tudo no 127.0.0.1, sem driver WireGuard).
 */
public class Harness {
    static int falhas = 0;
    static void ok(String nome, boolean cond, String extra) {
        System.out.println((cond ? "OK    " : "FALHA ") + nome + (extra == null || extra.isEmpty() ? "" : "  → " + extra));
        if (!cond) falhas++;
    }

    static String token;
    static int portaPainel;

    static String http(String metodo, String rota, String corpo, String tok, String host) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + portaPainel + rota).openConnection();
        c.setRequestMethod(metodo);
        if (tok != null) c.setRequestProperty("X-Token", tok);
        if (host != null) c.setRequestProperty("Host", host);
        if (corpo != null) {
            c.setDoOutput(true);
            c.getOutputStream().write(corpo.getBytes(StandardCharsets.UTF_8));
        }
        int code = c.getResponseCode();
        InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
        String r = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        return code + " " + r;
    }

    public static void main(String[] a) throws Exception {
        System.setProperty("sun.net.http.allowRestrictedHeaders", "true");
        String[] portas = Files.readString(Path.of(a[0])).trim().split(" ");
        portaPainel = Integer.parseInt(portas[0]);
        int portaPar = Integer.parseInt(portas[1]);

        // ---- painel: token e proteções
        String pagina = http("GET", "/", null, null, null);
        Matcher m = Pattern.compile("const TOKEN=\"([0-9A-F]+)\"").matcher(pagina);
        ok("Painel serve a página com token", pagina.startsWith("200") && m.find(), null);
        token = m.group(1);
        ok("API recusa sem token", http("POST", "/api/estado", "{}", null, null).startsWith("403"), null);
        ok("API recusa Host estranho (DNS rebinding)", http("POST", "/api/estado", "{}", token, "evil.example:" + portaPainel).startsWith("403"), null);
        ok("Página tem o bloco Robin Bug — Canais", pagina.contains("PONTE GAMER · por Robin Bug — @eusourobinbug") && pagina.contains("robin-bug.webp"), null);

        String minhaPub = Base64.getEncoder().encodeToString(new byte[32]);
        byte[] kb = new byte[32]; new SecureRandom().nextBytes(kb);
        minhaPub = Base64.getEncoder().encodeToString(kb);

        // ---- pareamento fechado
        Pareamento.Pedido fechado = Pareamento.doCodigo("127.0.0.1", "ABCD-EFGH");
        fechado.porta = portaPar;
        try { Pareamento.parear(fechado, minhaPub); ok("Recusa com pareamento fechado", false, "aceitou"); }
        catch (Exception e) { ok("Recusa com pareamento fechado", e.getMessage().contains("não está aberto"), e.getMessage()); }

        // ---- abre e pareia pelo QR
        JSONObject est = new JSONObject(http("POST", "/api/parear/abrir", "{}", token, null).substring(4));
        String uri = pareamento(est).optString("uri");
        String codigo = pareamento(est).optString("codigo");
        ok("Painel abriu pareamento com QR e código", uri.startsWith("pontegamer://parear?") && codigo.length() == 9, uri + " / " + codigo);
        String svg = pareamento(est).optString("qr");
        ok("QR em SVG", svg.startsWith("<svg") && svg.contains("path"), svg.length() + " chars");

        // segredo errado primeiro (não pode fechar a janela na 1ª falha)
        Pareamento.Pedido errado = Pareamento.doCodigo("127.0.0.1", "ZZZZ-ZZZZ");
        errado.porta = portaPar;
        try { Pareamento.parear(errado, minhaPub); ok("Recusa código errado", false, "aceitou"); }
        catch (Exception e) { ok("Recusa código errado", e.getMessage().contains("errado"), e.getMessage()); }

        Pareamento.Pedido p = Pareamento.doQr(uri.replace("h=" + Uri(uri, "h"), "h=127.0.0.1"));
        p.porta = portaPar;
        JSONObject d = Pareamento.parear(p, minhaPub);
        ok("Pareamento pelo QR (HMAC nos dois sentidos + chave do PC confere)", d.optString("pcPub").length() == 44, d.toString());
        ok("Dados do túnel", d.optString("tunCel").endsWith(".2") || d.optString("tunCel").matches("\\d+\\.\\d+\\.\\d+\\.\\d+"),
                "tunPc=" + d.optString("tunPc") + " tunCel=" + d.optString("tunCel") + " lanIp=" + d.optString("lanIp") + " mtu=" + d.optInt("mtu"));
        ok("Lista de endereços do PC", d.optJSONArray("endpoints") != null && d.optJSONArray("endpoints").length() > 0, String.valueOf(d.optJSONArray("endpoints")));

        // segredo reaproveitado depois de pareado: janela fechou
        try { Pareamento.parear(p, minhaPub); ok("QR não pode ser reusado", false, "aceitou"); }
        catch (Exception e) { ok("QR não pode ser reusado", e.getMessage().contains("não está aberto"), e.getMessage()); }

        // ---- pareamento pelo código digitado
        est = new JSONObject(http("POST", "/api/parear/abrir", "{}", token, null).substring(4));
        codigo = pareamento(est).optString("codigo");
        Pareamento.Pedido pc = Pareamento.doCodigo("127.0.0.1", codigo.toLowerCase());
        pc.porta = portaPar;
        JSONObject d2 = Pareamento.parear(pc, minhaPub);
        ok("Pareamento pelo código digitado (minúsculas, com hífen)", d2.optString("tunCel").equals(d.optString("tunCel")), "mesmo celular, mesmo IP " + d2.optString("tunCel"));

        // ---- QR adulterado (chave do PC trocada) tem que ser recusado
        est = new JSONObject(http("POST", "/api/parear/abrir", "{}", token, null).substring(4));
        uri = pareamento(est).optString("uri");
        String pkFalsa = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]);
        Pareamento.Pedido adult = Pareamento.doQr(uri.replaceAll("pk=[^&]+", "pk=" + pkFalsa).replace("h=" + Uri(uri, "h"), "h=127.0.0.1"));
        adult.porta = portaPar;
        try { Pareamento.parear(adult, minhaPub); ok("Recusa QR com chave do PC adulterada", false, "aceitou"); }
        catch (Exception e) { ok("Recusa QR com chave do PC adulterada", e.getMessage().contains("não confere"), e.getMessage()); }
        http("POST", "/api/parear/fechar", "{}", token, null);

        // ---- sonda de latência/perda e estado do PC
        Sonda s = new Sonda(InetAddress.getByName("127.0.0.1"), 47802);
        s.iniciar();
        Thread.sleep(4000);
        double[] r = s.rtt(false);
        ok("Sonda: PC respondendo", s.respondendo(), null);
        ok("Sonda: latência medida", r != null && r[2] >= 10, r == null ? "nada" : String.format("mediana %.2f ms, p95 %.2f ms, %d amostras", r[0], r[1], (int) r[2]));
        ok("Sonda: perda calculada", s.perda() >= 0 && s.perda() < 5, String.format("%.1f%%", s.perda()));
        ok("Sonda: estado do PC (IP local, transmissor)", s.estadoPc != null && s.estadoPc.has("lanIp"), String.valueOf(s.estadoPc));
        s.parar();

        // ---- teste de MTU
        String mtu = Sonda.testeMtu(InetAddress.getByName("127.0.0.1"), 47802, 1280);
        System.out.println(mtu.replaceAll("(?m)^", "        "));
        ok("Teste de MTU: todos os tamanhos voltaram", !mtu.contains(" 0/10") && mtu.contains("Sem problema de MTU"), null);

        // ---- teste TCP + UDP + vídeo simulado (padrão do streaming)
        String t = TestePonte.rodar("127.0.0.1", 47803, d.optString("tunCel"), 25, x -> System.out.println("        … " + x));
        System.out.println(t.replaceAll("(?m)^", "        "));
        ok("TestePonte: TCP", t.contains("✔ TCP 127.0.0.1:47803"), null);
        ok("TestePonte: UDP controle e porta negociada", t.contains("✔ UDP controle"), null);
        ok("TestePonte: vídeo simulado recebido", t.contains("Vídeo:") && !t.contains("✘"), null);

        // ---- origem fora do túnel é recusada pelo transmissor de teste (PC real); aqui só confere que a porta existe
        try (Socket so = new Socket("127.0.0.1", 47803)) { ok("Transmissor de teste escutando", so.isConnected(), null); }

        // ---- remover celular pelo painel
        String depois = http("POST", "/api/celular/remover", "{\"pub\":\"" + minhaPub + "\"}", token, null);
        ok("Remover celular pelo painel", depois.startsWith("200") && !depois.contains(minhaPub), null);

        System.out.println(falhas == 0 ? "\nTODOS OS TESTES PASSARAM" : "\n" + falhas + " FALHA(S)");
        System.exit(falhas == 0 ? 0 : 1);
    }

    static JSONObject pareamento(JSONObject est) throws Exception {
        String s = est.toString();
        int i = s.indexOf("\"pareamento\":");
        return new JSONObject(s.substring(i + 13, fimObjeto(s, i + 13)));
    }

    static int fimObjeto(String s, int ini) {
        int n = 0; boolean str = false;
        for (int i = ini; i < s.length(); i++) {
            char c = s.charAt(i);
            if (str) { if (c == '\\') i++; else if (c == '"') str = false; continue; }
            if (c == '"') str = true; else if (c == '{') n++; else if (c == '}' && --n == 0) return i + 1;
        }
        return s.length();
    }

    static String Uri(String uri, String k) { return android.net.Uri.parse(uri).getQueryParameter(k); }
}
