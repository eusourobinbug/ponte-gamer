package org.json;
import java.util.ArrayList;
public class JSONArray {
    final ArrayList<Object> l = new ArrayList<>();
    public int length() { return l.size(); }
    public JSONObject optJSONObject(int i) { Object o = l.get(i); return o instanceof JSONObject ? (JSONObject) o : null; }
    public String toString() { StringBuilder sb = new StringBuilder("["); for (int i = 0; i < l.size(); i++) { if (i > 0) sb.append(','); sb.append(JSONObject.escrever(l.get(i))); } return sb.append(']').toString(); }
}
