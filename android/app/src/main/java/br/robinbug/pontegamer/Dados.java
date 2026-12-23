package br.robinbug.pontegamer;

import android.content.Context;
import android.content.SharedPreferences;

import com.wireguard.crypto.Key;
import com.wireguard.crypto.KeyPair;

import org.json.JSONArray;
import org.json.JSONObject;

/** O que o celular guarda: a chave dele (gerada aqui, nunca sai do aparelho) e os dados do PC pareado. */
final class Dados {
    private final SharedPreferences sp;

    Dados(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("ponte", Context.MODE_PRIVATE);
    }

    /** Chave privada WireGuard do celular (criada na primeira vez). */
    synchronized Key chavePrivada() {
        String s = sp.getString("priv", null);
        try {
            if (s != null) return Key.fromBase64(s);
        } catch (Exception ignored) { }
        KeyPair kp = new KeyPair();
        sp.edit().putString("priv", kp.getPrivateKey().toBase64()).apply();
        return kp.getPrivateKey();
    }

    String chavePublica() {
        return new KeyPair(chavePrivada()).getPublicKey().toBase64();
    }

    boolean pareado() { return sp.contains("pcPub"); }

    void salvarPareamento(JSONObject d) {
        sp.edit()
                .putString("pcPub", d.optString("pcPub"))
                .putString("pcNome", d.optString("pcNome", "PC"))
                .putString("tunPc", d.optString("tunPc"))
                .putString("tunCel", d.optString("tunCel"))
                .putString("lanIp", d.optString("lanIp"))
                .putInt("mtu", d.optInt("mtu", 1280))
                .putInt("porta", d.optInt("porta", 51820))
                .putInt("sonda", d.optInt("sonda", 47802))
                .putInt("teste", d.optInt("teste", 47803))
                .putString("endpoints", d.optJSONArray("endpoints") == null ? "[]" : d.optJSONArray("endpoints").toString())
                .remove("ultimoEndpoint")
                .apply();
    }

    void esquecer() {
        String priv = sp.getString("priv", null);
        sp.edit().clear().putString("priv", priv).apply();
    }

    String pcPub() { return sp.getString("pcPub", ""); }
    String pcNome() { return sp.getString("pcNome", "PC"); }
    String tunPc() { return sp.getString("tunPc", "10.77.0.1"); }
    String tunCel() { return sp.getString("tunCel", "10.77.0.2"); }
    String lanIp() { return sp.getString("lanIp", ""); }
    int mtu() { return sp.getInt("mtu", 1280); }
    int portaSonda() { return sp.getInt("sonda", 47802); }
    int portaTeste() { return sp.getInt("teste", 47803); }

    JSONArray endpoints() {
        try { return new JSONArray(sp.getString("endpoints", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    /** O PC informa pelo túnel quando o IP local ou os endereços de internet mudam. */
    void atualizarDoPc(String lanIp, JSONArray endpoints, int mtu) {
        SharedPreferences.Editor e = sp.edit();
        if (mtu >= 1200 && mtu <= 1420) e.putInt("mtu", mtu);
        if (lanIp != null && !lanIp.isEmpty()) e.putString("lanIp", lanIp);
        if (endpoints != null && endpoints.length() > 0) e.putString("endpoints", endpoints.toString());
        e.apply();
    }

    String ultimoEndpoint() { return sp.getString("ultimoEndpoint", ""); }
    void ultimoEndpoint(String s) { sp.edit().putString("ultimoEndpoint", s).apply(); }

    int mbpsTeste() { return sp.getInt("mbpsTeste", 12); }
    void mbpsTeste(int v) { sp.edit().putInt("mbpsTeste", v).apply(); }
}
