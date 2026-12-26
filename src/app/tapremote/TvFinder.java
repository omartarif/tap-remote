package app.tapremote;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/** Looks for Android TV and Google TV devices on the Wi-Fi network. Use it from the main thread. */
final class TvFinder implements NsdManager.DiscoveryListener {
    interface Found {
        void onFound(String name, String host);
    }

    private static final String TYPE = "_androidtvremote2._tcp.";
    private final NsdManager nsd;
    private final Found found;
    private final Handler main = new Handler(Looper.getMainLooper());
    // Older phones can only look up one device at a time.
    private final ArrayDeque<NsdServiceInfo> queue = new ArrayDeque<NsdServiceInfo>();
    private final Set<String> done = new HashSet<String>();
    private boolean started, stopped, busy;

    TvFinder(Context c, Found f) {
        nsd = (NsdManager) c.getSystemService(Context.NSD_SERVICE);
        found = f;
    }

    void start() {
        if (nsd == null || started) return;
        started = true;
        try {
            nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, this);
        } catch (RuntimeException e) {
            stopped = true;
        }
    }

    void stop() {
        if (!started || stopped) return;
        stopped = true;
        try {
            nsd.stopServiceDiscovery(this);
        } catch (RuntimeException alreadyStopped) {
            // Fine.
        }
    }

    private void next() {
        if (busy || stopped) return;
        final NsdServiceInfo s = queue.poll();
        if (s == null) return;
        busy = true;
        try {
            nsd.resolveService(s, new NsdManager.ResolveListener() {
                @Override public void onResolveFailed(final NsdServiceInfo i, int error) {
                    main.postDelayed(new Runnable() {
                        @Override public void run() {
                            busy = false;
                            if (queue.size() < 20) queue.add(s);
                            next();
                        }
                    }, 700);
                }

                @Override public void onServiceResolved(final NsdServiceInfo i) {
                    main.post(new Runnable() {
                        @Override public void run() {
                            busy = false;
                            if (!stopped && i.getHost() != null && done.add(i.getServiceName())) {
                                found.onFound(i.getServiceName(), i.getHost().getHostAddress());
                            }
                            next();
                        }
                    });
                }
            });
        } catch (RuntimeException e) {
            busy = false;
        }
    }

    @Override public void onServiceFound(final NsdServiceInfo s) {
        main.post(new Runnable() {
            @Override public void run() {
                queue.add(s);
                next();
            }
        });
    }

    @Override public void onServiceLost(NsdServiceInfo s) {}
    @Override public void onDiscoveryStarted(String type) {}
    @Override public void onDiscoveryStopped(String type) {}
    @Override public void onStartDiscoveryFailed(String type, int error) {}
    @Override public void onStopDiscoveryFailed(String type, int error) {}
}
