package android.content;
import java.util.*;
public class SharedPreferences {
    final Map<String, Object> m = new HashMap<>();
    public synchronized String getString(String k, String d) { return m.containsKey(k) ? (String) m.get(k) : d; }
    @SuppressWarnings("unchecked") public synchronized Set<String> getStringSet(String k, Set<String> d) { return m.containsKey(k) ? (Set<String>) m.get(k) : d; }
    public synchronized Map<String, ?> getAll() { return new HashMap<>(m); }
    public synchronized boolean getBoolean(String k, boolean d) { return m.containsKey(k) ? (Boolean) m.get(k) : d; }
    public synchronized boolean contains(String k) { return m.containsKey(k); }
    public Editor edit() { return new Editor(); }
    public class Editor {
        final Map<String, Object> c = new LinkedHashMap<>();
        public Editor putString(String k, String v) { c.put(k, v); return this; }
        public Editor putStringSet(String k, Set<String> v) { c.put(k, v); return this; }
        public Editor putBoolean(String k, boolean v) { c.put(k, v); return this; }
        public Editor remove(String k) { c.put(k, null); return this; }
        public void apply() { synchronized (SharedPreferences.this) { c.forEach((k, v) -> { if (v == null) m.remove(k); else m.put(k, v); }); } }
    }
}
