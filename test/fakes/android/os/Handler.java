package android.os;
import java.util.*; import java.util.concurrent.*;
public class Handler {
    public static final ScheduledExecutorService MAIN = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "main-looper"); t.setDaemon(true); return t; });
    final List<Object[]> q = new ArrayList<>();
    public Handler(Looper l) {}
    public boolean post(Runnable r) { return postDelayed(r, 0); }
    public synchronized boolean postDelayed(Runnable r, long ms) {
        Object[] e = {r, null}; q.add(e);
        e[1] = MAIN.schedule(() -> { synchronized (Handler.this) { if (!q.remove(e)) return; } try { r.run(); } catch (Throwable t) { t.printStackTrace(); System.exit(9); } }, ms, TimeUnit.MILLISECONDS);
        return true;
    }
    public synchronized void removeCallbacks(Runnable r) { q.removeIf(e -> e[0] == r); }
}
