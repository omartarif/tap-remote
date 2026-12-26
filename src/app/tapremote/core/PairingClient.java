package app.tapremote.core;

import java.io.IOException;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Locale;
import javax.net.ssl.SSLSocket;

/** First-time pairing: the TV shows a 6-character code, and the code proves both sides are who they say. */
public final class PairingClient {
    public static final int PORT = 6467;
    private static final int STATUS_OK = 200;
    private static final int HEXADECIMAL = 3;
    private static final int ROLE_INPUT = 1;
    private static final int CODE_LENGTH = 6;

    private final Identity me;
    private final SSLSocket socket;

    /** Connects and asks the TV to show its code. Returns once the code is on the screen. */
    public PairingClient(Identity me, String host, int port, String phoneName) throws IOException, GeneralSecurityException {
        this.me = me;
        socket = Sockets.open(me, host, port, 10000);
        boolean ok = false;
        try {
            send(message().msg(10, new Pb().str(1, "atvremote").str(2, phoneName)));
            expect(11);
            Pb encoding = new Pb().num(1, HEXADECIMAL).num(2, CODE_LENGTH);
            send(message().msg(20, new Pb().msg(1, encoding).num(3, ROLE_INPUT)));
            expect(20);
            send(message().msg(30, new Pb().msg(1, encoding).num(2, ROLE_INPUT)));
            expect(31);
            ok = true;
        } finally {
            if (!ok) close();
        }
    }

    /** Returns false if the code does not match, so the person can try typing it again. */
    public boolean finish(String code) throws IOException, GeneralSecurityException {
        String c = code.trim().toUpperCase(Locale.ROOT);
        if (!c.matches("[0-9A-F]{6}")) return false;
        byte[] raw = Identity.hex(c);
        MessageDigest h = MessageDigest.getInstance("SHA-256");
        addKey(h, me.cert.getPublicKey());
        addKey(h, Sockets.serverCert(socket).getPublicKey());
        h.update(raw, 1, raw.length - 1);
        byte[] secret = h.digest();
        if (secret[0] != raw[0]) return false;
        try {
            send(message().msg(40, new Pb().bytes(1, secret)));
            expect(41);
        } finally {
            close();
        }
        return true;
    }

    public void close() { Sockets.quietClose(socket); }

    private static void addKey(MessageDigest h, PublicKey k) throws IOException {
        if (!(k instanceof RSAPublicKey)) throw new IOException("This TV uses a key type the app does not support");
        h.update(unsigned(((RSAPublicKey) k).getModulus()));
        h.update(unsigned(((RSAPublicKey) k).getPublicExponent()));
    }

    private static byte[] unsigned(BigInteger v) {
        byte[] b = v.toByteArray();
        if (b.length < 2 || b[0] != 0) return b;
        byte[] t = new byte[b.length - 1];
        System.arraycopy(b, 1, t, 0, t.length);
        return t;
    }

    private static Pb message() { return new Pb().num(1, 2).num(2, STATUS_OK); }

    private void send(Pb m) throws IOException {
        socket.getOutputStream().write(m.frame());
        socket.getOutputStream().flush();
    }

    private void expect(int field) throws IOException {
        Pb.Msg m = Pb.read(socket.getInputStream());
        if (m == null) throw new IOException("The TV closed the pairing screen");
        if (m.num(2) != STATUS_OK || !m.has(field)) throw new IOException("The TV refused to pair (" + m.num(2) + ")");
    }
}
