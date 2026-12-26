import app.tapremote.core.*;
import java.io.*;
import java.net.Socket;
import java.util.*;

public class CoreTest {
    static int base, fails = 0;
    static String ctl(String json) throws Exception {
        Socket s = new Socket("127.0.0.1", base + 9);
        s.getOutputStream().write((json + "\n").getBytes());
        String r = new BufferedReader(new InputStreamReader(s.getInputStream())).readLine();
        s.close();
        return r;
    }
    static void check(String what, boolean ok) throws Exception {
        System.out.println((ok ? "  ok   " : "  FAIL ") + what);
        if (!ok) { fails++; System.out.println("       " + ctl("{}")); }
    }
    static String log() throws Exception { String s = ctl("{}"); return s.substring(s.indexOf("\"log\"")); }
    static final AppLauncher.Cancel NO = new AppLauncher.Cancel() { public boolean cancelled() { return false; } };
    static List<String> l(String... s) { return Arrays.asList(s); }

    public static void main(String[] a) throws Exception {
        base = Integer.parseInt(a[0]);
        File f = new File(a[1]);
        f.delete();
        Identity me = Identity.load(f);
        me.cert.verify(me.cert.getPublicKey());
        check("identity is saved and reloaded", Identity.load(f).cert.equals(me.cert));

        try { RemoteClient.connect(me, "127.0.0.1", base, null, null); check("unpaired phone is refused", false); }
        catch (NotPairedException e) { check("unpaired phone is refused as not paired", true); }

        PairingClient p = new PairingClient(me, "127.0.0.1", base + 1, "Test phone");
        String code = ctl("{}").replaceAll(".*\"code\": \"([0-9A-F]{6})\".*", "$1");
        check("wrong code can be retyped", !p.finish((code.startsWith("0") ? "1" : "0") + code.substring(1)) && !p.finish("xyz"));
        check("right code pairs (lower case too)", p.finish(" " + code.toLowerCase() + " "));

        final int[] changes = {0}, closes = {0};
        RemoteClient tv = RemoteClient.connect(me, "127.0.0.1", base, null, new RemoteClient.Listener() {
            public void onChanged() { changes[0]++; }
            public void onClosed(RemoteClient c) { closes[0]++; }
        });
        Thread.sleep(300);
        check("connected, TV on, volume and open app known", tv.isOn() && tv.volume() == 30 && tv.volumeMax() == 100 && tv.app().contains("launcherx") && changes[0] > 0);

        AppLauncher.confirmMs = 1200; AppLauncher.marketMs = 700; AppLauncher.wakeMs = 700; AppLauncher.powerMs = 1500; AppLauncher.settleMs = 200;
        List<String> stremio = l("stremio:///", "market://launch?id=com.stremio.one");
        AppLauncher.Result r = AppLauncher.open(tv, stremio, l("com.stremio.one"), null, NO);
        check("Stremio opens with its own link", r.ok && "stremio:///".equals(r.provenLink) && tv.app().equals("com.stremio.one") && !log().contains("market"));
        r = AppLauncher.open(tv, l("netflix://"), l("com.netflix.ninja"), null, NO);
        check("Netflix opens straight from Stremio", r.ok && tv.app().equals("com.netflix.ninja"));
        r = AppLauncher.open(tv, l("vnd.youtube://"), l("com.google.android.youtube.tv"), null, NO);
        check("another app taking the link counts as opened", r.ok && tv.app().contains("smarttube"));

        ctl("{\"clear\":1}");
        long t = System.nanoTime();
        r = AppLauncher.open(tv, l("nothere://"), l("com.not.here"), null, NO);
        check("refused link fails fast", !r.ok && System.nanoTime() - t < 900e6);

        ctl("{\"clear\":1}");
        r = AppLauncher.open(tv, l("market://launch?id=org.example.tv", "store:org.example.tv"), l("org.example.tv"), null, NO);
        check("app without a link opens through its store page", r.ok && "store:org.example.tv".equals(r.provenLink) && log().contains("key:23:3") && tv.app().equals("org.example.tv"));

        ctl("{\"clear\":1,\"ignore\":[\"stremio:\"]}");
        r = AppLauncher.open(tv, stremio, l("com.stremio.one"), "stremio:///", NO);
        check("slow app with a proven link is left alone", r.ok && r.provenLink == null && !log().contains("market"));
        r = AppLauncher.open(tv, stremio, l("com.stremio.one"), null, NO);
        check("silent failure is reported", !r.ok && log().contains("market"));
        ctl("{\"ignore\":[]}");

        ctl("{\"clear\":1}");
        tv.key(24, RemoteClient.SHORT); tv.key(23, RemoteClient.HOLD); tv.key(23, RemoteClient.LET_GO);
        tv.text("Μάτριξ 3"); Thread.sleep(200);
        check("keys, long press and Greek text arrive", log().contains("key:24:3\", \"key:23:1\", \"key:23:2\", \"text:\\u039c\\u03ac\\u03c4\\u03c1\\u03b9\\u03be 3"));

        tv.key(26, RemoteClient.SHORT); Thread.sleep(200);
        check("power off is noticed", !tv.isOn());
        ctl("{\"clear\":1}");
        r = AppLauncher.open(tv, stremio, l("com.stremio.one"), null, NO);
        check("sleeping TV is woken, then the app opens", r.ok && tv.isOn() && log().indexOf("key:224") < log().indexOf("link:stremio") && !log().contains("key:26"));
        ctl("{\"clear\":1,\"on\":false,\"wakeup_works\":false}"); tv.close();
        Thread.sleep(200);
        check("closing is reported once", closes[0] == 1);

        tv = RemoteClient.connect(me, "127.0.0.1", base, tv.fingerprint, null);
        r = AppLauncher.open(tv, l("netflix://"), l("com.netflix.ninja"), null, NO);
        check("TV that ignores wake-up is turned on with power", r.ok && tv.isOn() && log().contains("key:26"));

        Thread.sleep(2500);
        check("pings are answered", ctl("{}").matches(".*\"pong\": [2-9].*") && !tv.isClosed());

        ctl("{\"drop\":1}"); Thread.sleep(300);
        check("lost connection is noticed", tv.isClosed());

        ctl("{\"report\":false,\"clear\":1}");
        tv = RemoteClient.connect(me, "127.0.0.1", base, tv.fingerprint, null);
        r = AppLauncher.open(tv, stremio, l("com.stremio.one"), null, NO);
        check("TV that never names apps: one link, no guessing", r.ok && r.provenLink == null && !log().contains("market"));
        tv.close();

        try { RemoteClient.connect(me, "127.0.0.1", base, "00", null); check("a different TV is refused", false); }
        catch (NotPairedException e) { check("a different TV at the same address is refused", true); }
        ctl("{\"forget\":1}");
        try { RemoteClient.connect(me, "127.0.0.1", base, null, null); check("forgotten phone", false); }
        catch (NotPairedException e) { check("TV that forgot the phone asks to pair again", true); }
        try { RemoteClient.connect(me, "127.0.0.1", base + 5, null, null); check("unreachable", false); }
        catch (NotPairedException e) { check("unreachable is not 'unpaired'", false); }
        catch (IOException e) { check("unreachable TV is a connection problem, not a pairing one", true); }
        check("simulated TV saw no malformed message", !log().contains("ASSERT") && !log().contains("other:"));
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
