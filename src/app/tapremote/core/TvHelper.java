package app.tapremote.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.SecureRandom;

/** How the phone and this app's copy on the TV talk to each other. The phone always makes the connection. */
public final class TvHelper {
    public static final String OPEN = "tapremotetv://open?app=";
    private static final int WAIT_MS = 20000, MAX_LIST = 8 << 20, MAX_KEY = 64;

    // Not final so that the tests can shorten it.
    public static long answerMs = 12000;

    public interface Source {
        String text();
    }

    private TvHelper() {}

    /** On the phone: returns the TV's list of apps as JSON, or null if this app is not installed on the TV. */
    public static String fetchApps(RemoteClient tv, AppLauncher.Cancel cancel) throws IOException {
        AppLauncher.wake(tv, cancel);
        SecureRandom random = new SecureRandom();
        int port = 20000 + random.nextInt(10000); // Below the range that systems hand out for outgoing connections.
        String key = Long.toHexString(random.nextLong() | Long.MIN_VALUE);
        int refused = tv.linkErrors();
        String link = "tapremotetv://apps?port=" + port + "&key=" + key;
        tv.link(link);
        long end = System.nanoTime() + answerMs * 1000000L;
        while (System.nanoTime() < end && tv.linkErrors() == refused && !tv.isClosed() && !cancel.cancelled()) {
            Socket s = new Socket();
            try {
                s.connect(new InetSocketAddress(tv.host(), port), 1500);
                s.setSoTimeout(WAIT_MS);
                s.getOutputStream().write((key + "\n").getBytes(Pb.UTF8));
                s.getOutputStream().flush();
                String list = readAll(s.getInputStream());
                if (list.startsWith("[")) return list;
            } catch (IOException notYet) {
                // The TV needs a moment to open the port.
            } finally {
                Sockets.quietClose(s);
            }
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        if (tv.isClosed()) throw new HungUpException(link);
        return null;
    }

    /** On the TV: waits for the phone that holds the key, answers it once, and closes the port. */
    public static void serveOnce(String port, String key, Source source) {
        ServerSocket server = null;
        try {
            int p = Integer.parseInt(port);
            if (p < 1024 || p > 65535 || key == null || key.length() < 8) return;
            server = new ServerSocket(p);
            String text = source.text();
            long end = System.nanoTime() + WAIT_MS * 1000000L;
            while (true) {
                long left = (end - System.nanoTime()) / 1000000L;
                if (left <= 0) return;
                server.setSoTimeout((int) left);
                Socket s = server.accept();
                try {
                    s.setSoTimeout(3000);
                    if (!key.equals(readLine(s.getInputStream()))) continue;
                    OutputStream out = s.getOutputStream();
                    out.write(text.getBytes(Pb.UTF8));
                    out.flush();
                    s.shutdownOutput();
                    s.getInputStream().read(); // Until the phone has it all and hangs up.
                    return;
                } catch (IOException e) {
                    // Try again until time runs out.
                } finally {
                    Sockets.quietClose(s);
                }
            }
        } catch (IOException e) {
            // The phone shows that nothing arrived.
        } catch (RuntimeException e) {
            // A link with a bad port number.
        } finally {
            if (server != null) {
                try {
                    server.close();
                } catch (IOException ignored) {
                    // Nothing useful to do.
                }
            }
        }
    }

    static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int c; (c = in.read()) >= 0 && c != '\n'; ) {
            if (sb.length() >= MAX_KEY) return "";
            sb.append((char) c);
        }
        return sb.toString();
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (int n; (n = in.read(b)) > 0; ) {
            o.write(b, 0, n);
            if (o.size() > MAX_LIST) throw new IOException("List too long");
        }
        return new String(o.toByteArray(), Pb.UTF8);
    }
}
