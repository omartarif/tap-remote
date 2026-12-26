package app.tapremote.core;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;

/** Offers one file, this app's own APK, to the TV over the home network while the setup screen is open. */
public final class FileServer {
    public interface Listener {
        /** Called on a background thread: false when a download starts, true when it is complete. */
        void onDownload(boolean finished);
    }

    private final ServerSocket server;
    private final File file;
    private final String name;
    private final Listener listener;

    public FileServer(File file, String name, int firstPort, Listener l) throws IOException {
        this.file = file;
        this.name = name;
        listener = l;
        ServerSocket s = null;
        for (int p = firstPort; s == null; p++) {
            try {
                s = new ServerSocket(p);
            } catch (IOException taken) {
                if (p >= firstPort + 9) throw taken;
            }
        }
        server = s;
        Thread t = new Thread("file-server") {
            @Override public void run() { loop(); }
        };
        t.setDaemon(true);
        t.start();
    }

    public int port() { return server.getLocalPort(); }

    public void close() {
        try {
            server.close();
        } catch (IOException ignored) {
            // Nothing useful to do.
        }
    }

    private void loop() {
        while (!server.isClosed()) {
            try {
                final Socket s = server.accept();
                new Thread("file-send") {
                    @Override public void run() {
                        try {
                            answer(s);
                        } catch (IOException e) {
                            // The TV can ask again.
                        } finally {
                            Sockets.quietClose(s);
                        }
                    }
                }.start();
            } catch (IOException closed) {
                // Checked at the top of the loop.
            }
        }
    }

    private void answer(Socket s) throws IOException {
        s.setSoTimeout(10000);
        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), Pb.UTF8), 1024);
        String request = in.readLine();
        for (String h = request; h != null && h.length() > 0; h = in.readLine()) {
            // The headers do not matter.
        }
        if (request == null) return;
        OutputStream out = s.getOutputStream();
        boolean head = request.startsWith("HEAD ");
        if (!head && !request.startsWith("GET ") || request.contains("favicon")) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes(Pb.UTF8));
            return;
        }
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/vnd.android.package-archive\r\nContent-Length: " + file.length()
                + "\r\nContent-Disposition: attachment; filename=\"" + name + "\"\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes(Pb.UTF8));
        if (head) return;
        if (listener != null) listener.onDownload(false);
        InputStream f = new FileInputStream(file);
        try {
            byte[] b = new byte[16384];
            for (int n; (n = f.read(b)) > 0; ) out.write(b, 0, n);
        } finally {
            f.close();
        }
        out.flush();
        s.shutdownOutput();
        if (listener != null) listener.onDownload(true);
    }
}
