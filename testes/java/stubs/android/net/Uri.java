package android.net;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
/** Stub de teste (desktop). */
public class Uri {
    private final java.net.URI u;
    private Uri(String s) { u = java.net.URI.create(s); }
    public static Uri parse(String s) { return new Uri(s); }
    public String getScheme() { return u.getScheme(); }
    public String getHost() { return u.getHost(); }
    public String getQueryParameter(String k) {
        String q = u.getRawQuery();
        if (q == null) return null;
        for (String p : q.split("&")) {
            int i = p.indexOf('=');
            if (i > 0 && p.substring(0, i).equals(k)) return URLDecoder.decode(p.substring(i + 1), StandardCharsets.UTF_8);
        }
        return null;
    }
}
