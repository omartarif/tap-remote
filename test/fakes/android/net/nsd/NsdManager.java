package android.net.nsd;
public class NsdManager {
    public static final int PROTOCOL_DNS_SD = 1; public volatile String name, host; int fails = 1;
    public interface DiscoveryListener { void onServiceFound(NsdServiceInfo s); void onServiceLost(NsdServiceInfo s); void onDiscoveryStarted(String t); void onDiscoveryStopped(String t); void onStartDiscoveryFailed(String t, int e); void onStopDiscoveryFailed(String t, int e); }
    public interface ResolveListener { void onResolveFailed(NsdServiceInfo i, int e); void onServiceResolved(NsdServiceInfo i); }
    public void discoverServices(String t, int p, DiscoveryListener l) { if (name != null) new Thread(() -> { NsdServiceInfo i = new NsdServiceInfo(); i.n = name; l.onServiceFound(i); }).start(); }
    public void stopServiceDiscovery(DiscoveryListener l) {}
    public void resolveService(NsdServiceInfo s, ResolveListener l) { new Thread(() -> { if (fails-- > 0) { l.onResolveFailed(s, 3); return; } s.h = host; l.onServiceResolved(s); }).start(); }
}
