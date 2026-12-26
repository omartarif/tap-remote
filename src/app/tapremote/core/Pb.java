package app.tapremote.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.Map;

/** The small part of protocol buffers this app needs: write fields, read the last value of a field. */
public final class Pb {
    static final Charset UTF8 = Charset.forName("UTF-8");
    private static final int MAX_FRAME = 1 << 20;
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    public Pb num(int field, long v) {
        varint(out, (long) field << 3);
        varint(out, v);
        return this;
    }

    public Pb bytes(int field, byte[] v) {
        varint(out, ((long) field << 3) | 2);
        varint(out, v.length);
        out.write(v, 0, v.length);
        return this;
    }

    public Pb str(int field, String v) { return bytes(field, v.getBytes(UTF8)); }

    public Pb msg(int field, Pb v) { return bytes(field, v.done()); }

    public byte[] done() { return out.toByteArray(); }

    /** The message with its length in front, as it goes on the wire. */
    public byte[] frame() {
        ByteArrayOutputStream f = new ByteArrayOutputStream();
        varint(f, out.size());
        byte[] b = done();
        f.write(b, 0, b.length);
        return f.toByteArray();
    }

    private static void varint(ByteArrayOutputStream o, long v) {
        while ((v & ~0x7FL) != 0) {
            o.write((int) ((v & 0x7F) | 0x80));
            v >>>= 7;
        }
        o.write((int) v);
    }

    /** Reads one length-prefixed message, or returns null at a clean end of stream. */
    public static Msg read(InputStream in) throws IOException {
        long len = 0;
        for (int shift = 0; ; shift += 7) {
            int b = in.read();
            if (b < 0) {
                if (shift == 0) return null;
                throw new IOException("Connection cut");
            }
            len |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) break;
            if (shift > 28) throw new IOException("Bad length");
        }
        if (len > MAX_FRAME) throw new IOException("Message too long");
        byte[] buf = new byte[(int) len];
        int n = 0;
        while (n < buf.length) {
            int r = in.read(buf, n, buf.length - n);
            if (r < 0) throw new IOException("Connection cut");
            n += r;
        }
        return new Msg(buf);
    }

    public static final class Msg {
        private final Map<Integer, Object> f = new HashMap<Integer, Object>();
        private final byte[] b;
        private int p = 0;

        public Msg(byte[] data) throws IOException {
            b = data;
            while (p < b.length) {
                long tag = readVarint();
                int field = (int) (tag >>> 3);
                switch ((int) (tag & 7)) {
                    case 0: f.put(field, readVarint()); break;
                    case 1: skip(8); break;
                    case 2: {
                        long n = readVarint();
                        if (n < 0 || n > b.length - p) throw new IOException("Bad field length");
                        byte[] v = new byte[(int) n];
                        System.arraycopy(b, p, v, 0, v.length);
                        p += v.length;
                        f.put(field, v);
                        break;
                    }
                    case 5: skip(4); break;
                    default: throw new IOException("Bad field type");
                }
            }
        }

        private void skip(int n) throws IOException {
            if (n > b.length - p) throw new IOException("Bad field length");
            p += n;
        }

        private long readVarint() throws IOException {
            long v = 0;
            for (int shift = 0; shift < 64; shift += 7) {
                if (p >= b.length) throw new IOException("Cut varint");
                int x = b[p++];
                v |= (long) (x & 0x7F) << shift;
                if ((x & 0x80) == 0) return v;
            }
            throw new IOException("Bad varint");
        }

        public boolean has(int field) { return f.containsKey(field); }

        public long num(int field) {
            Object v = f.get(field);
            return v instanceof Long ? (Long) v : 0;
        }

        public byte[] bytes(int field) {
            Object v = f.get(field);
            return v instanceof byte[] ? (byte[]) v : new byte[0];
        }

        public String str(int field) { return new String(bytes(field), UTF8); }

        public Msg msg(int field) throws IOException { return new Msg(bytes(field)); }
    }
}
