package android.util;
/** Stub de teste (desktop): mesma semântica das flags usadas pela Ponte Gamer. */
public class Base64 {
    public static final int DEFAULT = 0, NO_PADDING = 1, NO_WRAP = 2, URL_SAFE = 8;
    public static byte[] decode(String s, int f) {
        return ((f & URL_SAFE) != 0 ? java.util.Base64.getUrlDecoder() : java.util.Base64.getDecoder()).decode(s);
    }
    public static String encodeToString(byte[] b, int f) {
        java.util.Base64.Encoder e = (f & URL_SAFE) != 0 ? java.util.Base64.getUrlEncoder() : java.util.Base64.getEncoder();
        if ((f & NO_PADDING) != 0) e = e.withoutPadding();
        return e.encodeToString(b);
    }
}
