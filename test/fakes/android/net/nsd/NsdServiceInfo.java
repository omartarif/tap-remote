package android.net.nsd;
public class NsdServiceInfo { public String n, h; public String getServiceName() { return n; }
    public java.net.InetAddress getHost() { try { return h == null ? null : java.net.InetAddress.getByName(h); } catch (Exception e) { return null; } } }
