package br.robinbug.pontegamer;

import android.net.Uri;
import android.os.Build;
import android.util.Base64;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pareamento com o componente do PC, pela rede de casa (só na primeira vez).
 * O celular manda a chave pública dele autenticada com HMAC-SHA256 do segredo do QR (ou do código
 * digitado); o PC responde com os dados do túnel, também autenticados. Nenhuma chave privada viaja.
 */
final class Pareamento {
    static final int PORTA_PADRAO = 47801;
    static final String ALFABETO = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    static final class Pedido {
        String host;
        int porta = PORTA_PADRAO;
        byte[] segredo;
        byte[] pcPubEsperada; // vem no QR; com código digitado não há
    }

    static Pedido doQr(String texto) {
        Uri u = Uri.parse(texto.trim());
        if (!"pontegamer".equals(u.getScheme()) || !"parear".equals(u.getHost()))
            throw new IllegalArgumentException("Este QR não é da Ponte Gamer. Use o QR que aparece no painel da Ponte Gamer no PC.");
        Pedido p = new Pedido();
        p.host = u.getQueryParameter("h");
        p.porta = Integer.parseInt(u.getQueryParameter("p"));
        p.segredo = Base64.decode(u.getQueryParameter("k"), Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
        p.pcPubEsperada = Base64.decode(u.getQueryParameter("pk"), Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
        if (p.host == null || p.segredo.length < 16 || p.pcPubEsperada.length != 32)
            throw new IllegalArgumentException("QR incompleto. Gere um novo no PC.");
        return p;
    }

    static Pedido doCodigo(String ip, String codigo) {
        String n = normalizar(codigo);
        if (n.length() != 8) throw new IllegalArgumentException("O código tem 8 letras/números (ex.: ABCD-2345).");
        if (ip == null || ip.trim().isEmpty()) throw new IllegalArgumentException("Digite o IP do PC que aparece no painel.");
        Pedido p = new Pedido();
        p.host = ip.trim();
        p.segredo = n.getBytes(StandardCharsets.UTF_8);
        return p;
    }

    static String normalizar(String c) {
        StringBuilder sb = new StringBuilder();
        for (char ch : (c == null ? "" : c).toUpperCase(Locale.ROOT).toCharArray())
            if (ALFABETO.indexOf(ch) >= 0) sb.append(ch);
        return sb.toString();
    }

    /** Faz o pareamento (rodar fora da thread da tela). Devolve os dados do túnel já conferidos. */
    static JSONObject parear(Pedido p, String minhaPub) throws Exception {
        byte[] n = new byte[16];
        new SecureRandom().nextBytes(n);
        String nonce = Base64.encodeToString(n, Base64.NO_WRAP);
        JSONObject dentro = new JSONObject()
                .put("pub", minhaPub)
                .put("nome", nomeAparelho())
                .put("n", nonce);
        String d = Base64.encodeToString(dentro.toString().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        String mac = Base64.encodeToString(hmac(p.segredo, "PG1-REQ|" + d), Base64.NO_WRAP);
        String pedido = new JSONObject().put("v", 1).put("d", d).put("mac", mac).toString() + "\n";

        String linha;
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(p.host, p.porta), 5000);
            s.setSoTimeout(10000);
            OutputStream o = s.getOutputStream();
            o.write(pedido.getBytes(StandardCharsets.UTF_8));
            o.flush();
            linha = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8)).readLine();
        } catch (java.net.ConnectException | java.net.SocketTimeoutException e) {
            throw new Exception("Não achei o PC em " + p.host + ". Confira se o celular está no mesmo Wi-Fi e se a Ponte Gamer está aberta no PC.");
        }
        if (linha == null) throw new Exception("O PC fechou a conexão.");
        JSONObject r = new JSONObject(linha);
        if (r.has("erro")) throw new Exception(r.getString("erro"));
        String dr = r.getString("d");
        byte[] macR = Base64.decode(r.getString("mac"), Base64.NO_WRAP);
        if (!MessageDigest.isEqual(macR, hmac(p.segredo, "PG1-RESP|" + nonce + "|" + dr)))
            throw new Exception("Resposta do PC não confere (segredo diferente). Gere um novo QR.");
        JSONObject dados = new JSONObject(new String(Base64.decode(dr, Base64.NO_WRAP), StandardCharsets.UTF_8));
        if (p.pcPubEsperada != null) {
            byte[] pk = Base64.decode(dados.getString("pcPub"), Base64.NO_WRAP);
            if (!MessageDigest.isEqual(pk, p.pcPubEsperada)) throw new Exception("A chave do PC não confere com a do QR.");
        }
        return dados;
    }

    static byte[] hmac(byte[] chave, String msg) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(chave, "HmacSHA256"));
        return m.doFinal(msg.getBytes(StandardCharsets.UTF_8));
    }

    static String nomeAparelho() {
        String m = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER;
        String mod = Build.MODEL == null ? "Android" : Build.MODEL;
        String nome = mod.toLowerCase(Locale.ROOT).startsWith(m.toLowerCase(Locale.ROOT)) ? mod : (m + " " + mod);
        return nome.trim();
    }
}
