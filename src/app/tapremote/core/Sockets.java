package app.tapremote.core;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;

final class Sockets {
    private Sockets() {}

    /**
     * Opens a TLS connection. Throws SSLException or RefusedException if the TV was reached but turned us down,
     * and any other IOException if it could not be reached.
     */
    static SSLSocket open(Identity me, String host, int port, int timeoutMs) throws IOException, GeneralSecurityException {
        Socket raw = new Socket();
        boolean reached = false;
        try {
            raw.setTcpNoDelay(true);
            raw.connect(new InetSocketAddress(host, port), timeoutMs);
            reached = true;
            raw.setSoTimeout(timeoutMs);
            SSLSocket s = (SSLSocket) me.sockets().createSocket(raw, host, port, true);
            s.setUseClientMode(true);
            s.startHandshake();
            return s;
        } catch (IOException e) {
            quietClose(raw);
            if (reached && !(e instanceof SSLException) && !(e instanceof SocketTimeoutException)) throw new RefusedException(e);
            throw e;
        } catch (RuntimeException e) {
            quietClose(raw);
            throw e;
        }
    }

    static Certificate serverCert(SSLSocket s) throws IOException { return s.getSession().getPeerCertificates()[0]; }

    static String fingerprint(Certificate c) throws GeneralSecurityException {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(c.getPublicKey().getEncoded());
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(Integer.toHexString((b & 0xff) | 0x100).substring(1));
        return sb.toString();
    }

    static void quietClose(Socket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (IOException ignored) {
            // Nothing useful to do.
        }
    }
}
