package android.content;
public class Context {
    public static final int MODE_PRIVATE = 0; public static final String NSD_SERVICE = "servicediscovery";
    final java.util.Map<String, SharedPreferences> p = new java.util.HashMap<>(); public final java.io.File dir; public final android.net.nsd.NsdManager nsd = new android.net.nsd.NsdManager();
    public Context(java.io.File d) { dir = d; }
    public Context getApplicationContext() { return this; }
    public java.io.File getFilesDir() { return dir; }
    public Object getSystemService(String n) { return nsd; }
    public synchronized SharedPreferences getSharedPreferences(String n, int m) { return p.computeIfAbsent(n, k -> new SharedPreferences()); }
}
