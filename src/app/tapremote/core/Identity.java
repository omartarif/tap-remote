package app.tapremote.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509TrustManager;

/** This phone's own key and certificate. The TV remembers the certificate when you pair. */
public final class Identity {
    public final PrivateKey key;
    public final X509Certificate cert;

    private Identity(PrivateKey key, X509Certificate cert) {
        this.key = key;
        this.cert = cert;
    }

    /** Every install up to version 1.6 used this name. A TV keeps one phone per name, so a second phone pushed out the first. */
    private static final String OLD_NAME = "tapremote";

    /** Whether this phone has a name that no other phone uses. */
    public boolean hasOwnName() { return !("CN=" + OLD_NAME).equals(cert.getSubjectX500Principal().getName()); }

    private static String newName() {
        String hex = Long.toHexString(new SecureRandom().nextLong() | Long.MIN_VALUE);
        return OLD_NAME + "-" + hex.substring(0, 12);
    }

    public static synchronized Identity load(File file) throws GeneralSecurityException, IOException {
        if (file.exists()) {
            try {
                DataInputStream in = new DataInputStream(new FileInputStream(file));
                try {
                    byte[] k = new byte[in.readInt()];
                    in.readFully(k);
                    byte[] c = new byte[in.readInt()];
                    in.readFully(c);
                    return new Identity(KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(k)), parse(c));
                } finally {
                    in.close();
                }
            } catch (Exception damaged) {
                // Fall through and make a new one. The TV will ask to pair again.
            }
        }
        return create(file, newName());
    }

    /** Makes a new key and a certificate with this name. For the app, the name comes from newName(). */
    public static synchronized Identity create(File file, String name) throws GeneralSecurityException, IOException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair kp = g.generateKeyPair();
        byte[] der = selfSigned(kp, name);
        File tmp = new File(file.getPath() + ".tmp");
        DataOutputStream out = new DataOutputStream(new FileOutputStream(tmp));
        try {
            byte[] k = kp.getPrivate().getEncoded();
            out.writeInt(k.length);
            out.write(k);
            out.writeInt(der.length);
            out.write(der);
        } finally {
            out.close();
        }
        if (!tmp.renameTo(file)) throw new IOException("Could not save the pairing key");
        return new Identity(kp.getPrivate(), parse(der));
    }

    private static X509Certificate parse(byte[] der) throws GeneralSecurityException {
        return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
    }

    /**
     * TVs use certificates they made themselves, so there is no authority to check against.
     * The pairing code proves which TV it is, and RemoteClient then compares the key on every connection.
     */
    public SSLSocketFactory sockets() throws GeneralSecurityException {
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(new KeyManager[] {new OneKey()}, new TrustManager[] {new AcceptThenCompare()}, new SecureRandom());
        return ctx.getSocketFactory();
    }

    private static final class AcceptThenCompare implements X509TrustManager {
        @Override public void checkClientTrusted(X509Certificate[] c, String t) {}
        @Override public void checkServerTrusted(X509Certificate[] c, String t) {}
        @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
    }

    /** Always offers our certificate, even when the TV lists issuers that do not match it. */
    private final class OneKey extends X509ExtendedKeyManager {
        @Override public String chooseClientAlias(String[] t, Principal[] i, Socket s) { return "me"; }
        @Override public String chooseEngineClientAlias(String[] t, Principal[] i, SSLEngine e) { return "me"; }
        @Override public String[] getClientAliases(String t, Principal[] i) { return new String[] {"me"}; }
        @Override public String[] getServerAliases(String t, Principal[] i) { return null; }
        @Override public String chooseServerAlias(String t, Principal[] i, Socket s) { return null; }
        @Override public X509Certificate[] getCertificateChain(String a) { return new X509Certificate[] {cert}; }
        @Override public PrivateKey getPrivateKey(String a) { return key; }
    }

    // ---- A minimal X.509 v3 certificate, written by hand because Android has no public API for it ----

    static byte[] selfSigned(KeyPair kp, String cn) throws GeneralSecurityException {
        byte[] alg = tlv(0x30, cat(hex("06092a864886f70d01010b"), hex("0500"))); // sha256WithRSAEncryption
        byte[] name = tlv(0x30, tlv(0x31, tlv(0x30, cat(hex("0603550403"), tlv(0x0c, cn.getBytes(Pb.UTF8))))));
        byte[] validity = tlv(0x30, cat(utc("200101000000Z"), utc("491231235959Z")));
        byte[] basic = tlv(0x30, cat(hex("0603551d13"), tlv(0x04, tlv(0x30, cat(hex("0101ff"), hex("020100"))))));
        byte[] tbs = tlv(0x30, cat(
                tlv(0xa0, hex("020102")),
                tlv(0x02, new BigInteger(63, new SecureRandom()).add(BigInteger.ONE).toByteArray()),
                alg, name, validity, name,
                ((RSAPublicKey) kp.getPublic()).getEncoded(),
                tlv(0xa3, tlv(0x30, basic))));
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(kp.getPrivate());
        s.update(tbs);
        return tlv(0x30, cat(tbs, alg, tlv(0x03, cat(new byte[] {0}, s.sign()))));
    }

    private static byte[] utc(String t) { return tlv(0x17, t.getBytes(Pb.UTF8)); }

    private static byte[] tlv(int tag, byte[] v) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(tag);
        if (v.length < 0x80) {
            o.write(v.length);
        } else if (v.length < 0x100) {
            o.write(0x81);
            o.write(v.length);
        } else {
            o.write(0x82);
            o.write(v.length >> 8);
            o.write(v.length & 0xff);
        }
        o.write(v, 0, v.length);
        return o.toByteArray();
    }

    private static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parts) o.write(p, 0, p.length);
        return o.toByteArray();
    }

    static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }
}
