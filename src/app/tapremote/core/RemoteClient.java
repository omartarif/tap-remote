package app.tapremote.core;

import java.io.IOException;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.security.GeneralSecurityException;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;

/** A live connection to the TV: sends keys, text and app links, and tracks what the TV reports back. */
public final class RemoteClient {
    public static final int PORT = 6466;

    public static final int SHORT = 3, HOLD = 1, LET_GO = 2;
    public static final int KEY_OK = 23, KEY_POWER = 26, KEY_WAKEUP = 224;

    // What this app can do: ping, keys, text input (also reports the open app), power, volume, app links.
    private static final int FEATURES = 1 | 2 | 4 | 32 | 64 | 512;
    /** The TV pings every 5 seconds, so this much silence means the connection is dead. */
    private static final int SILENCE_MS = 16000;

    public interface Listener {
        void onChanged();
        void onClosed(RemoteClient c);
    }

    public interface Check {
        boolean ok();
    }

    private final SSLSocket socket;
    private final Listener listener;
    private final Object lock = new Object();
    public final String fingerprint;

    private int features = FEATURES;
    private boolean ready, on, muted, closed;
    private String app = "";
    private int linkErrors, volume, volumeMax;
    // The text box on the TV. The keyboard is 1 when shown, -1 when hidden, 0 while the TV has not said.
    private boolean boxOpen, boxSecret;
    private String boxText = "", boxHint = "";
    private int boxId, boxTextId, keyboard;
    private long boxVersion;

    /**
     * Connects and returns once the TV is ready for commands.
     *
     * A TV that does not know this phone often just hangs up, which looks the same as a glitch. So a hang-up is
     * tried once more, and only a second one counts as "not paired".
     *
     * @param expected fingerprint saved from an earlier connection, or null the first time
     */
    public static RemoteClient connect(Identity me, String host, int port, String expected, Listener l)
            throws IOException, GeneralSecurityException {
        try {
            return new RemoteClient(me, host, port, expected, l);
        } catch (RefusedException first) {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw first;
            }
            try {
                return new RemoteClient(me, host, port, expected, l);
            } catch (RefusedException second) {
                throw new NotPairedException("The TV did not accept this phone", second);
            }
        }
    }

    private RemoteClient(Identity me, String host, int port, String expected, Listener l) throws IOException, GeneralSecurityException {
        listener = l;
        try {
            socket = Sockets.open(me, host, port, 5000);
        } catch (SSLException e) {
            throw new NotPairedException("The TV did not accept this phone", e);
        }
        boolean ok = false;
        try {
            fingerprint = Sockets.fingerprint(Sockets.serverCert(socket));
            if (expected != null && !expected.equals(fingerprint)) {
                throw new NotPairedException("This is not the TV you paired with", null);
            }
            // The TV speaks first. With TLS 1.3 a refusal only shows up here, on the first read.
            try {
                handle(Pb.read(socket.getInputStream()));
            } catch (SocketTimeoutException e) {
                throw e;
            } catch (SSLException e) {
                throw new NotPairedException("The TV did not accept this phone", e);
            } catch (IOException e) {
                throw new RefusedException(e);
            }
            socket.setSoTimeout(SILENCE_MS);
            Thread t = new Thread("tv-reader") {
                @Override public void run() { readLoop(); }
            };
            t.setDaemon(true);
            t.start();
            await(new Check() {
                @Override public boolean ok() { return ready; }
            }, 6000);
            synchronized (lock) {
                if (!ready) throw new IOException("The TV did not answer");
            }
            ok = true;
        } finally {
            if (!ok) close();
        }
    }

    private void readLoop() {
        try {
            while (true) handle(Pb.read(socket.getInputStream()));
        } catch (IOException e) {
            close();
        } catch (RuntimeException e) {
            close();
        }
        if (listener != null) listener.onClosed(this);
    }

    private void handle(Pb.Msg m) throws IOException {
        if (m == null) throw new IOException("The TV closed the connection");
        Pb reply = null;
        synchronized (lock) {
            if (m.has(1)) {
                features = FEATURES & (int) m.msg(1).num(1);
                reply = new Pb().msg(1, new Pb().num(1, features)
                        .msg(2, new Pb().num(3, 1).str(4, "1").str(5, "atvremote").str(6, "1.0.0")));
            } else if (m.has(2)) {
                reply = new Pb().msg(2, new Pb().num(1, features));
            } else if (m.has(8)) {
                reply = new Pb().msg(9, new Pb().num(1, m.msg(8).num(1)));
            } else if (m.has(3)) {
                if (m.msg(3).msg(2).has(90)) linkErrors++;
            } else if (m.has(20)) {
                Pb.Msg info = m.msg(20).msg(1);
                // A text box got or lost the focus. Without one, the TV only names the app.
                boxOpen = m.msg(20).has(2) || info.num(1) != 0;
                if (info.has(12)) app = info.str(12);
                boxId = (int) info.num(1);
                boxTextId = 0;
                boxText = "";
                boxSecret = isSecret((int) info.num(2));
                boxHint = boxOpen ? info.str(10) : "";
                if (m.msg(20).has(2)) readBox(m.msg(20).msg(2));
                boxVersion++;
            } else if (m.has(21)) {
                // The TV's keyboard was shown or hidden.
                keyboard = m.msg(21).num(1) != 0 ? 1 : -1;
            } else if (m.has(22)) {
                // The text changed, by our own edit or by someone else's.
                if (m.msg(22).has(2)) {
                    boxOpen = true;
                    readBox(m.msg(22).msg(2));
                    boxVersion++;
                }
            } else if (m.has(40)) {
                on = m.msg(40).num(1) != 0;
                ready = true;
            } else if (m.has(50)) {
                Pb.Msg v = m.msg(50);
                volumeMax = (int) v.num(6);
                volume = (int) v.num(7);
                muted = v.num(8) != 0;
            }
            lock.notifyAll();
        }
        if (reply != null) send(reply);
        if (listener != null && !m.has(8)) listener.onChanged();
    }

    private void readBox(Pb.Msg text) {
        if (text.has(1)) boxTextId = (int) text.num(1);
        boxText = text.str(2);
        if (text.has(6)) boxHint = text.str(6);
    }

    /** Whether an Android input type is one of the password kinds. */
    private static boolean isSecret(int type) {
        int kind = type & 0xfff;
        return kind == 0x81 || kind == 0x91 || kind == 0xe1 || kind == 0x12;
    }

    /** The text box that is open on the TV. */
    public static final class TextBox {
        public final String text, hint;
        public final boolean secret;
        public final long id;
        /** Goes up with every report from the TV. */
        public final long version;

        TextBox(String text, String hint, boolean secret, long id, long version) {
            this.text = text;
            this.hint = hint;
            this.secret = secret;
            this.id = id;
            this.version = version;
        }
    }

    /** The open text box, or null when there is none or the TV has put its keyboard away. */
    public TextBox textBox() {
        synchronized (lock) {
            return boxOpen && keyboard >= 0 && !closed ? new TextBox(boxText, boxHint, boxSecret, boxId, boxVersion) : null;
        }
    }

    /**
     * Replaces the characters from start up to end in the TV's text box, and leaves the cursor after the new text.
     * With start equal to end, the text goes in at the cursor.
     */
    public void edit(int start, int end, String text) throws IOException {
        int box, state;
        synchronized (lock) {
            box = boxId;
            state = boxTextId;
        }
        Pb replace = new Pb().num(1, start).num(2, end).str(3, text);
        // "box" 0 means that no box is known. The TV then types the text as key presses.
        send(new Pb().msg(21, new Pb().num(1, box).num(2, state).msg(3, new Pb().num(1, 1).msg(2, replace))));
    }

    /** Takes a text as the box's content, for a TV that does not report changes. */
    void assume(String text) {
        synchronized (lock) {
            if (boxOpen) boxText = text;
        }
    }

    private void send(Pb m) throws IOException {
        byte[] b = m.frame();
        synchronized (socket) {
            socket.getOutputStream().write(b);
            socket.getOutputStream().flush();
        }
    }

    public void key(int code, int how) throws IOException { send(new Pb().msg(10, new Pb().num(1, code).num(2, how))); }

    public void link(String url) throws IOException { send(new Pb().msg(90, new Pb().str(1, url))); }

    /** Types at the cursor of whatever is selected on the TV, whether or not it has reported a text box. */
    public void text(String s) throws IOException { edit(s.length(), s.length(), s); }

    /** Waits until the check passes, the connection closes, or time runs out. Returns whether it passed. */
    public boolean await(Check c, long ms) {
        long end = System.nanoTime() + ms * 1000000L;
        synchronized (lock) {
            while (true) {
                if (c.ok()) return true;
                long left = (end - System.nanoTime()) / 1000000L;
                if (closed || left <= 0) return false;
                try {
                    lock.wait(Math.min(left, 200));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
    }

    public void close() {
        synchronized (lock) {
            closed = true;
            lock.notifyAll();
        }
        Sockets.quietClose(socket);
    }

    /** The TV's address, as this connection sees it. */
    public String host() { return socket.getInetAddress().getHostAddress(); }

    /** This phone's address on the network it shares with the TV. */
    public InetAddress phoneAddress() { return socket.getLocalAddress(); }

    public boolean isClosed() { synchronized (lock) { return closed; } }
    public boolean isOn() { synchronized (lock) { return on; } }
    public String app() { synchronized (lock) { return app; } }
    public int linkErrors() { synchronized (lock) { return linkErrors; } }
    public int volume() { synchronized (lock) { return volume; } }
    public int volumeMax() { synchronized (lock) { return volumeMax; } }
    public boolean muted() { synchronized (lock) { return muted; } }
}
