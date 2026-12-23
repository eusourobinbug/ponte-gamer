package org.json;
import java.util.LinkedHashMap;
import java.util.Map;
/** Stub mínimo de org.json para rodar as classes Android no desktop (só o que a Ponte Gamer usa). */
public class JSONObject {
    final Map<String, Object> m = new LinkedHashMap<>();
    public JSONObject() { }
    public JSONObject(String s) throws JSONException { Leitor r = new Leitor(s); Object o = r.valor(); if (!(o instanceof JSONObject)) throw new JSONException("não é objeto"); m.putAll(((JSONObject) o).m); }
    public JSONObject put(String k, Object v) { m.put(k, v); return this; }
    public JSONObject put(String k, int v) { m.put(k, v); return this; }
    public JSONObject put(String k, long v) { m.put(k, v); return this; }
    public boolean has(String k) { return m.containsKey(k); }
    public String getString(String k) throws JSONException { Object o = m.get(k); if (o == null) throw new JSONException("falta " + k); return o.toString(); }
    public String optString(String k) { return optString(k, ""); }
    public String optString(String k, String d) { Object o = m.get(k); return o == null || o == NULL ? d : o.toString(); }
    public int optInt(String k) { return optInt(k, 0); }
    public int optInt(String k, int d) { Object o = m.get(k); return o instanceof Number ? ((Number) o).intValue() : d; }
    public long optLong(String k) { Object o = m.get(k); return o instanceof Number ? ((Number) o).longValue() : 0; }
    public boolean optBoolean(String k) { return optBoolean(k, false); }
    public boolean optBoolean(String k, boolean d) { Object o = m.get(k); return o instanceof Boolean ? (Boolean) o : d; }
    public JSONArray optJSONArray(String k) { Object o = m.get(k); return o instanceof JSONArray ? (JSONArray) o : null; }
    public static final Object NULL = new Object();
    public String toString() { StringBuilder sb = new StringBuilder("{"); boolean p = true; for (Map.Entry<String, Object> e : m.entrySet()) { if (!p) sb.append(','); p = false; sb.append(escrever(e.getKey())).append(':').append(escrever(e.getValue())); } return sb.append('}').toString(); }
    static String escrever(Object o) {
        if (o == null || o == NULL) return "null";
        if (o instanceof Number || o instanceof Boolean || o instanceof JSONObject || o instanceof JSONArray) return o.toString();
        StringBuilder sb = new StringBuilder("\"");
        for (char c : o.toString().toCharArray()) { if (c == '"' || c == '\\') sb.append('\\').append(c); else if (c < 32) sb.append(String.format("\\u%04x", (int) c)); else sb.append(c); }
        return sb.append('"').toString();
    }
    static final class Leitor {
        final String s; int i;
        Leitor(String s) { this.s = s; }
        void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
        Object valor() throws JSONException {
            ws(); char c = s.charAt(i);
            if (c == '{') { i++; JSONObject o = new JSONObject(); ws(); if (s.charAt(i) == '}') { i++; return o; }
                while (true) { ws(); String k = (String) valor(); ws(); i++; o.m.put(k, valor()); ws(); char d = s.charAt(i++); if (d == '}') return o; } }
            if (c == '[') { i++; JSONArray a = new JSONArray(); ws(); if (s.charAt(i) == ']') { i++; return a; }
                while (true) { a.l.add(valor()); ws(); char d = s.charAt(i++); if (d == ']') return a; } }
            if (c == '"') { i++; StringBuilder sb = new StringBuilder(); while (true) { char d = s.charAt(i++); if (d == '"') return sb.toString();
                if (d == '\\') { char e = s.charAt(i++); switch (e) { case 'n': sb.append('\n'); break; case 't': sb.append('\t'); break; case 'r': sb.append('\r'); break; case 'b': sb.append('\b'); break; case 'f': sb.append('\f'); break;
                    case 'u': sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break; default: sb.append(e); } } else sb.append(d); } }
            if (s.startsWith("true", i)) { i += 4; return true; }
            if (s.startsWith("false", i)) { i += 5; return false; }
            if (s.startsWith("null", i)) { i += 4; return NULL; }
            int ini = i; while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
            String n = s.substring(ini, i);
            if (n.isEmpty()) throw new JSONException("JSON inválido em " + ini);
            if (n.contains(".") || n.contains("e") || n.contains("E")) return Double.parseDouble(n);
            long v = Long.parseLong(n); return v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE ? (Object) (int) v : (Object) v;
        }
    }
}
