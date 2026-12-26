package app.tapremote;
import android.content.Context; import android.os.Handler; import java.io.*; import java.net.Socket; import java.net.ServerSocket; import java.util.*; import java.util.concurrent.*; import app.tapremote.core.*;
/** Runs the connection manager and app list on a normal computer, with small stand-ins for the Android classes. */
public class TvTest {
    static int fails = 0;
    static String ctl(String j) throws Exception { Socket s = new Socket("127.0.0.1", 6475); s.getOutputStream().write((j + "\n").getBytes()); String r = new BufferedReader(new InputStreamReader(s.getInputStream())).readLine(); s.close(); return r; }
    static void check(String w, boolean ok) throws Exception { System.out.println((ok ? "  ok   " : "  FAIL ") + w); if (!ok) { fails++; System.out.println("       " + ctl("{}")); } }
    interface T { boolean ok() throws Exception; }
    static boolean soon(long ms, T t) throws Exception { long e = System.nanoTime() + ms * 1000000; while (System.nanoTime() < e) { if (t.ok()) return true; Thread.sleep(20); } return t.ok(); }
    static void ui(Runnable r) throws Exception { Handler.MAIN.submit(r).get(5, TimeUnit.SECONDS); }
    static String open(Tv tv, String id) throws Exception { CompletableFuture<String> f = new CompletableFuture<>(); ui(() -> tv.open(id, e -> f.complete(e == null ? "ok" : e))); try { return f.get(25, TimeUnit.SECONDS); } catch (TimeoutException e) { return "TIMEOUT"; } }
    static void pairAs(Identity me) throws Exception { PairingClient p = new PairingClient(me, "127.0.0.1", 6467, "Test"); if (!p.finish(ctl("{}").replaceAll(".*\"code\": \"([0-9A-F]{6})\".*", "$1"))) throw new IOException("pairing"); }
    static boolean connects(Identity me) throws Exception { try { RemoteClient.connect(me, "127.0.0.1", 6466, null, null).close(); return true; } catch (NotPairedException e) { return false; } }
    static String play(Tv tv, String link) throws Exception { CompletableFuture<String> f = new CompletableFuture<>(); ui(() -> tv.play(link, e -> f.complete(e == null ? "ok" : e))); try { return f.get(25, TimeUnit.SECONDS); } catch (TimeoutException e) { return "TIMEOUT"; } }
    static String box() throws Exception { return new org.json.JSONObject(ctl("{}")).getJSONObject("box").getString("text"); }
    /** Opens a text box on the simulated TV, types one text after another into it, and returns what the TV ends up with. */
    static String write(Tv tv, String box, String... texts) throws Exception { ctl("{\"clear\":1,\"box\":" + box + "}"); long id = new org.json.JSONObject(box).getLong("id"); if (!soon(1000, () -> tv.client().textBox() != null && tv.client().textBox().id == id)) return "NO BOX"; for (String t : texts) { tv.write(t); Thread.sleep(25); } String last = texts[texts.length - 1]; soon(6000, () -> box().equals(last)); Thread.sleep(150); return box(); }
    static String names(List<Apps.App> l) { StringBuilder s = new StringBuilder(); for (Apps.App a : l) s.append(a.name).append(","); return s.toString(); }

    static String icon(int back, int shape, int size) throws Exception { java.awt.image.BufferedImage i = new java.awt.image.BufferedImage(96, 96, java.awt.image.BufferedImage.TYPE_INT_ARGB); java.awt.Graphics2D g = i.createGraphics(); g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON); g.setColor(new java.awt.Color(back, true)); g.fillRoundRect(0, 0, 96, 96, 30, 30); g.setColor(new java.awt.Color(shape, true)); g.fillOval(48 - size / 2, 48 - size / 2, size, size); ByteArrayOutputStream o = new ByteArrayOutputStream(); javax.imageio.ImageIO.write(i, "png", o); return Base64.getEncoder().encodeToString(o.toByteArray()); }
    static int near(int a, int b) { return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255)) + Math.abs((a & 255) - (b & 255)); }
    static int main(int back, int shape, int size) throws Exception { java.awt.image.BufferedImage i = javax.imageio.ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(icon(back, shape, size)))); return MainColor.of(i.getRGB(0, 0, 96, 96, null, 0, 96)); }

    public static void main(String[] a) throws Exception {
        check("black icon with a red shape is red", near(main(0xFF000000, 0xFFE50914, 40), 0xFFE50914) < 40);
        check("a large calm blue beats a small loud red", near(main(0xFF3F6FA5, 0xFFFF2010, 28), 0xFF3F6FA5) < 40);
        check("white icon with a small red shape is red", near(main(0xFFFFFFFF, 0xFFFF0000, 28), 0xFFFF0000) < 60);
        check("mostly purple icon with a white shape is purple", near(main(0xFF6A35C9, 0xFFFFFFFF, 40), 0xFF6A35C9) < 20);
        int grey = main(0xFF050505, 0xFF111111, 30); check("a black icon still shows on the dark remote " + Integer.toHexString(grey), (grey & 255) > 60);
        check("a white icon stays white", (main(0xFFFFFFFF, 0xFFEEEEEE, 30) & 255) > 240); check("an empty picture gives no color", MainColor.of(new int[100]) == 0);
        double worst = 99; for (int k = 0; k < 0x1000000; k += 0x1357) { int col = MainColor.ink(k | 0xFF000000); double[] w = {.2126, .7152, .0722}; double[] v = new double[2]; int[] pair = {k, col}; for (int n = 0; n < 2; n++) for (int j = 0; j < 3; j++) { double q = (pair[n] >> (16 - 8 * j) & 255) / 255.0; v[n] += w[j] * (q <= .03928 ? q / 12.92 : Math.pow((q + .055) / 1.055, 2.4)); } worst = Math.min(worst, (Math.max(v[0], v[1]) + .05) / (Math.min(v[0], v[1]) + .05)); }
        check("names are readable on any color, at worst " + String.format("%.1f", worst), worst > 4);

        Context c = new Context(java.nio.file.Files.createTempDirectory("tv").toFile());
        Tv tv = Tv.get(c); int[] pushes = {0};
        ui(() -> { tv.watch(() -> pushes[0]++); tv.hold(); });
        check("starts with no TV", soon(500, () -> tv.status() == Tv.Status.NO_TV));
        check("opening an app with no TV says so instead of hanging", !open(tv, "stremio").equals("TIMEOUT"));

        // ---- Two phones ----
        File shared1 = File.createTempFile("shared", "1"), shared2 = File.createTempFile("shared", "2"); shared1.delete(); shared2.delete();
        Identity a1 = Identity.create(shared1, "tapremote"), a2 = Identity.create(shared2, "tapremote"); pairAs(a1); check("up to 1.6: the first phone works", connects(a1)); pairAs(a2); check("until a second one is paired (the fault)", !connects(a1) && connects(a2));
        shared1.delete(); shared2.delete(); File own1 = File.createTempFile("own", "1"), own2 = File.createTempFile("own", "2"); own1.delete(); own2.delete(); Identity b1 = Identity.load(own1), b2 = Identity.load(own2); pairAs(b1); pairAs(b2);
        check("now both work side by side, and the earlier phone too", connects(b1) && connects(b2) && connects(a2) && b1.hasOwnName() && !a2.hasOwnName());
        // This phone starts out with a shared name, as after an update from 1.6.
        Identity.create(new File(c.getFilesDir(), "identity"), "tapremote");

        BlockingQueue<String> steps = new LinkedBlockingQueue<>(); Tv.PairStep st = (ok, e) -> steps.add(ok ? "ok" : e);
        tv.startPairing("127.0.0.77", st); check("wrong address is explained", steps.poll(15, TimeUnit.SECONDS).startsWith("No answer"));
        tv.startPairing("127.0.0.1", st); check("code appears", "ok".equals(steps.poll(15, TimeUnit.SECONDS)));
        String code = ctl("{}").replaceAll(".*\"code\": \"([0-9A-F]{6})\".*", "$1");
        tv.finishPairing("127.0.0.1", "Living room", (code.charAt(0) == '0' ? "1" : "0") + code.substring(1), st); check("wrong code can be retried", steps.poll(5, TimeUnit.SECONDS).contains("does not match"));
        tv.finishPairing("127.0.0.1", "Living room", code, st); check("right code pairs", "ok".equals(steps.poll(5, TimeUnit.SECONDS)));
        check("and connects by itself", soon(5000, () -> tv.status() == Tv.Status.READY && tv.client() != null));
        check("under a name of its own, so the other phone still works", Identity.load(new File(c.getFilesDir(), "identity")).hasOwnName() && !new File(c.getFilesDir(), "identity.next").exists() && connects(a2));

        check("Stremio opens", open(tv, "stremio").equals("ok") && tv.client().app().equals("com.stremio.one"));
        check("the working link is remembered", "stremio:///".equals(tv.apps.provenLink(tv.apps.find("stremio"))));
        check("nothing marked as opening afterwards", tv.opening().isEmpty() && pushes[0] > 2);
        ctl("{\"clear\":1,\"ignore\":[\"netflix:\",\"https://www.netflix\"]}");
        ui(() -> tv.open("netflix", null)); Thread.sleep(300); long t = System.nanoTime();
        check("a second tap replaces one that is stuck", open(tv, "stremio").equals("ok") && System.nanoTime() - t < 3e9);
        ctl("{\"ignore\":[]}");

        // Seen on a real TV: "Can't process intent", then a question about which browser to use.
        ctl("{\"clear\":1}"); c.getSharedPreferences("apps", 0).edit().putString("link:youtube", "https://www.youtube.com").apply();
        check("YouTube opens SmartTube Beta", open(tv, "youtube").equals("ok") && tv.client().app().equals("org.smarttube.beta"));
        check("without a message or a browser question, even with the old link saved", !ctl("{}").contains("toast:") && !ctl("{}").contains("browser-chooser"));
        ctl("{\"clear\":1}"); long y = System.nanoTime();
        check("the same when SmartTube is already open, and at once", open(tv, "youtube").equals("ok") && System.nanoTime() - y < 1e9 && !ctl("{}").contains("toast:") && !ctl("{}").contains("browser-chooser"));
        ctl("{\"ignore\":[\"vnd.youtube\"]}"); open(tv, "stremio"); ctl("{\"clear\":1}");
        check("a slow start is waited for, with no second link", open(tv, "youtube").equals("ok") && ctl("{}").split("link:").length == 2);
        ctl("{\"ignore\":[],\"clear\":1}");
        c.getSharedPreferences("apps", 0).edit().putString("own", "[{\"package\":\"org.smarttube.beta\",\"name\":\"SmartTube\"}]").apply(); open(tv, "stremio");
        check("a SmartTube button added in an earlier version works too", open(tv, "org.smarttube.beta").equals("ok") && !ctl("{}").contains("toast:") && !ctl("{}").contains("market:"));

        // ---- Typing along with the TV ----
        check("no text box, no typing", tv.client().textBox() == null);
        ctl("{\"box\":{\"id\":7,\"text\":\"cat\",\"hint\":\"Search films\"}}"); check("a box that opens on the TV is noticed, with its text", soon(1000, () -> tv.client().textBox() != null) && tv.client().textBox().text.equals("cat") && tv.client().textBox().hint.equals("Search films") && !tv.client().textBox().secret);
        check("a hint is not taken for the app's name", !tv.apps.onTv().toString().contains("Search films"));
        ctl("{\"box\":{\"id\":7,\"text\":\"cat\",\"shown\":false}}"); check("and so is the TV's keyboard going away", soon(1000, () -> tv.client().textBox() == null));
        ctl("{\"box\":null}"); String B = "{\"id\":8,\"text\":\"\"";
        check("typing letter by letter", write(tv, B + "}", "Π", "Πα", "Παρ", "Παρά", "Παράσ", "Παράσι", "Παράσιτα").equals("Παράσιτα"));
        check("backspace and autocorrect only replace the end", write(tv, "{\"id\":9,\"text\":\"the mtrix\"}", "the matrix").equals("the matrix") && ctl("{}").contains("edit:5:9:atrix"));
        check("clearing the box", write(tv, "{\"id\":10,\"text\":\"old search\"}", "").equals("") && ctl("{}").contains("edit:0:10:"));
        check("an emoji is not cut in two", write(tv, "{\"id\":11,\"text\":\"\"}", "a\uD83D\uDE00", "a\uD83D\uDE01").equals("a\uD83D\uDE01"));
        check("a TV that only inserts is handled with Backspace", write(tv, "{\"id\":12,\"text\":\"\",\"insert_only\":true}", "strangr", "stranger things").equals("stranger things"));
        ctl("{\"clear\":1}"); check("and is remembered", write(tv, "{\"id\":13,\"text\":\"abcd\",\"insert_only\":true}", "abX").equals("abX") && ctl("{}").contains("\"key:67:3\", \"key:67:3\", \"edit:2:2:X\""));
        ctl("{\"drop\":1,\"box\":null}"); soon(500, () -> tv.client() == null); soon(6000, () -> tv.client() != null);
        check("a TV that never reports the text", write(tv, "{\"id\":14,\"text\":\"\",\"silent\":true}", "do", "dog", "dot").equals("dot"));
        check("a password box that answers in dots", write(tv, "{\"id\":15,\"text\":\"\",\"type\":129,\"dots\":true}", "s3", "s3cr", "s3cret").equals("s3cret") && tv.client().textBox().secret);
        ctl("{\"clear\":1}"); write(tv, "{\"id\":16,\"text\":\"\",\"digits\":true}", "12a"); int tries = ctl("{}").split("edit:").length - 1; tv.write("12ab"); Thread.sleep(1500); int more = ctl("{}").split("edit:").length - 1 - tries; check("a box that refuses letters does not start a fight (" + tries + ", then " + more + ")", box().startsWith("12") && tries <= 4 && more <= 1);
        write(tv, "{\"id\":17,\"text\":\"\"}", "x"); ctl("{\"tvtypes\":\"xyz\"}"); check("text entered on the TV comes back", soon(1000, () -> tv.client().textBox().text.equals("xyz")));
        ctl("{\"clear\":1}"); tv.write("xyz!"); tv.enter(); Thread.sleep(400); check("Enter waits for the text", ctl("{}").contains("\"edit:3:3:!\", \"key:66:3\""));
        ctl("{\"clear\":1,\"moved\":0}"); tv.key(22, RemoteClient.SHORT); Thread.sleep(300); check("a pointer on the TV ignores a press without length", ctl("{}").contains("\"moved\": 0"));
        tv.key(22, RemoteClient.HOLD); Thread.sleep(400); tv.key(22, RemoteClient.LET_GO); check("and moves while the arrow is held", soon(1000, () -> { int m = new org.json.JSONObject(ctl("{}")).getInt("moved"); return m > 300 && m < 700; }));
        ctl("{\"clear\":1}"); tv.key(19, RemoteClient.HOLD); tv.key(20, RemoteClient.HOLD); tv.letGoOfKeys(); tv.key(19, RemoteClient.LET_GO); Thread.sleep(300); String up = ctl("{}"); check("leaving the app lets go of every held key, once", up.contains("key:19:2") && up.contains("key:20:2") && up.split("key:19:2").length == 2);
        ctl("{\"box\":null,\"clear\":1}"); soon(1000, () -> tv.client().textBox() == null); tv.write("lost"); tv.type("blind"); Thread.sleep(300); check("without a box only the manual way sends", ctl("{}").contains("\"text:blind\"") && !ctl("{}").contains("lost"));

        // ---- Sharing from the phone's YouTube app ----
        String[][] shares = {{"https://youtu.be/dQw4w9WgXcQ", "dQw4w9WgXcQ"}, {"https://youtu.be/dQw4w9WgXcQ?si=AbC_123-xyz&t=95", "dQw4w9WgXcQ?t=95"}, {"Watch this! https://www.youtube.com/watch?v=-Qw4_9Wg-c_&list=PL123&t=1h2m3s now", "-Qw4_9Wg-c_?t=3723"}, {"https://youtube.com/shorts/abcdefghijk?feature=share", "abcdefghijk"},
            {"https://www.youtube.com/live/abcdefghijk?si=x", "abcdefghijk"}, {"https://music.youtube.com/watch?v=abcdefghijk&si=q", "abcdefghijk"}, {"m.youtube.com/watch?app=desktop&v=abcdefghijk#t=2m", "abcdefghijk?t=120"}, {"https://youtu.be/abcdefghijk?t=0", "abcdefghijk"}, {"https://youtu.be/abcdefghijk?t=40s", "abcdefghijk?t=40"},
            {"https://youtube.com/playlist?list=PLabc_123-x&si=zz", "www.youtube.com/playlist?list=PLabc_123-x"}, {"https://youtube.com/@NASA?si=k", "www.youtube.com/@NASA"}, {"https://www.youtube.com/channel/UCLA_DiR1FfKNvjuUpBHmylQ/videos", "www.youtube.com/channel/UCLA_DiR1FfKNvjuUpBHmylQ"}};
        String wrong = ""; for (String[] x : shares) if (!("vnd.youtube://" + x[1]).equals(YouTubeLink.forTv(x[0]))) wrong += x[0] + " -> " + YouTubeLink.forTv(x[0]) + "; "; check("every kind of YouTube link is understood " + wrong, wrong.isEmpty());
        for (String x : new String[]{null, "", "hello", "https://play.google.com/store/apps/details?id=com.google.android.youtube", "https://youtube.com/", "https://notyoutube.com/watch?v=abcdefghijk", "https://youtu.be/short", "https://example.com/?u=youtube.community/abcdefghijk"}) if (YouTubeLink.forTv(x) != null) wrong += x + " -> " + YouTubeLink.forTv(x) + "; "; check("and nothing else is taken for one " + wrong, wrong.isEmpty());
        ctl("{\"clear\":1}"); check("a shared video starts on the TV", play(tv, YouTubeLink.forTv(shares[1][0])).equals("ok") && soon(1000, () -> ctl("{}").contains("\"log\": [\"link:vnd.youtube://dQw4w9WgXcQ?t=95\"]")) && tv.client().app().equals("org.smarttube.beta"));
        ctl("{\"clear\":1}"); check("so does the next one, while SmartTube is open", play(tv, "vnd.youtube://abcdefghijk").equals("ok") && soon(1000, () -> ctl("{}").contains("\"log\": [\"link:vnd.youtube://abcdefghijk\"]")));
        ctl("{\"on\":false,\"drop\":1,\"clear\":1}"); soon(500, () -> tv.client() == null); check("a sleeping TV is woken for it", play(tv, "vnd.youtube://abcdefghijk").equals("ok") && ctl("{}").contains("\"on\": true"));
        Thread.sleep(400); tv.key(3, RemoteClient.SHORT); soon(2000, () -> tv.client() != null && tv.client().app().contains("launcherx")); ctl("{\"hangup\":true,\"refuse\":[\"vnd.youtube\"]}"); check("no YouTube app on the TV: says so", play(tv, "vnd.youtube://abcdefghijk").contains("Check that SmartTube")); ctl("{\"hangup\":false,\"refuse\":[]}"); soon(3000, () -> tv.client() != null);
        check("sharing does not change what the YouTube button does", !"vnd.youtube://abcdefghijk".equals(tv.apps.provenLink(tv.apps.find("youtube"))));

        ctl("{\"clear\":1}"); check("Kodi before it was ever seen: its store page opens, and nothing is pressed", open(tv, "kodi").contains("Press OK on Open") && tv.client().app().equals("com.android.vending") && !ctl("{}").contains("key:"));
        tv.key(23, RemoteClient.SHORT); soon(2000, () -> tv.client().app().equals("org.xbmc.kodi")); open(tv, "stremio"); ctl("{\"clear\":1}");
        check("after that one time it opens by itself", open(tv, "kodi").equals("ok") && tv.client().app().equals("org.xbmc.kodi") && ctl("{}").contains("key:23:3"));
        check("package names and links can be added by hand", tv.apps.addByHand("org.example.films", "Films") && tv.apps.addByHand("films://home", "Films 2") && tv.apps.addByHand("com.google.android.youtube", "x"));
        check("nonsense cannot", !tv.apps.addByHand("hello", "x") && !tv.apps.addByHand("a b://c", "x") && !tv.apps.addByHand("tapremotetv://open?app=x", "x") && !tv.apps.addByHand("", "x"));
        ctl("{\"clear\":1}"); String gone1 = open(tv, "films://home"); check("a link added by hand is sent as it is", ctl("{}").contains("link:films://home") && gone1.contains("did not open Films 2"));
        check("a phone's YouTube page leads to the YouTube button", names(tv.apps.chosen()).equals("Stremio,Netflix,YouTube,Disney+,Prime Video,Spotify,Films,Films 2,"));
        ui(() -> tv.apps.choose(Arrays.asList("stremio", "netflix", "youtube", "disney", "prime", "spotify")));
        int was = tv.apps.find("stremio").color; tv.apps.setColor("stremio", "#123456"); check("a picked color is used", tv.apps.find("stremio").color == 0xFF123456 && tv.apps.chosen().get(0).color == 0xFF123456 && tv.apps.json(tv.apps.chosen()).getJSONObject(0).getBoolean("picked"));
        tv.apps.setColor("stremio", "red"); check("only real colors are", tv.apps.find("stremio").color == 0xFF123456); tv.apps.setColor("stremio", null); check("and it can go back", tv.apps.find("stremio").color == was);
        ctl("{\"app\":\"org.example.radio\"}"); ctl("{\"drop\":1}");
        check("a dropped connection comes back by itself", soon(500, () -> tv.client() == null) && soon(6000, () -> tv.client() != null && tv.client().app().equals("org.example.radio")));
        ui(() -> tv.apps.addFromTv("org.example.radio", "Ράδιο")); ui(() -> tv.apps.addFromTv("com.stremio.one", "x"));
        check("own app is added once, known app is not duplicated", names(tv.apps.chosen()).equals("Stremio,Netflix,YouTube,Disney+,Prime Video,Spotify,Ράδιο,"));
        ctl("{\"app\":\"com.google.android.apps.tv.launcherx\",\"drop\":1}"); soon(500, () -> tv.client() == null); soon(6000, () -> tv.client() != null);
        check("own app opens through its store page", open(tv, "org.example.radio").equals("ok") && tv.client().app().equals("org.example.radio"));
        ctl("{\"clear\":1}"); open(tv, "stremio"); long t2 = System.nanoTime(); String r = open(tv, "org.example.radio");
        check("and goes straight there the next time", r.equals("ok") && System.nanoTime() - t2 < 5e9 && !ctl("{}").contains("market://launch"));
        ui(() -> tv.apps.choose(Arrays.asList("netflix", "org.example.radio", "nonsense", "netflix")));
        check("order is saved, junk ignored", names(tv.apps.chosen()).equals("Netflix,Ράδιο,") && names(tv.apps.notChosen()).equals("YouTube,Disney+,Prime Video,Spotify,HBO Max,Apple TV,Plex,Twitch,"));
        check("app removed from the list still opens from an old home-screen icon", open(tv, "stremio").equals("ok"));

        // ---- The list of installed apps ----
        check("before any list: apps the TV has shown, with their names", tv.apps.onTv().toString().contains("\"name\":\"Stremio\"") && !tv.apps.hasList());
        TvHelper.answerMs = 1500; BlockingQueue<String> got = new LinkedBlockingQueue<>(); Tv.Listed told = (n, e) -> got.add(n + ":" + e);
        ui(() -> tv.readApps(told)); check("not installed on the TV: says so", "-1:null".equals(got.poll(5, TimeUnit.SECONDS)));
        // Seen on a real Chromecast: it hangs up on a link that nothing there opens, instead of refusing it.
        ctl("{\"hangup\":true}"); ui(() -> tv.readApps(told));
        String hung = got.poll(12, TimeUnit.SECONDS); check("the same when the TV hangs up instead of answering (" + hung + ")", "-1:null".equals(hung));
        check("and the remote is connected again straight away", soon(1000, () -> tv.status() == Tv.Status.READY && tv.client() != null && !tv.client().isClosed()));
        ctl("{\"hangup\":false,\"helper\":true}"); TvHelper.answerMs = 8000;
        String list = "[{\"package\":\"com.stremio.one\",\"name\":\"Stremio\",\"icon\":\"" + icon(0xFF1B1140, 0xFF7B5BF5, 60) + "\"},{\"package\":\"com.google.android.youtube.tv\",\"name\":\"YouTube\",\"icon\":\"\"},{\"package\":\"org.smarttube.beta\",\"name\":\"SmartTube beta\",\"icon\":\"\"},{\"package\":\"gr.ert.tv\",\"name\":\"ΕΡΤFLIX\",\"icon\":\"" + icon(0xFF000000, 0xFF00A0DC, 50) + "\"},{\"package\":\"org.xbmc.kodi\",\"name\":\"Kodi\",\"icon\":\"\"}]";
        ui(() -> tv.readApps(told)); Thread side = new Thread(() -> { try { soon(5000, () -> ctl("{}").contains("\"helper_request\": \"tapremotetv")); String q = ctl("{}").replaceAll(".*\"helper_request\": \"([^\"]*)\".*", "$1"); Thread.sleep(600);
            int port = Integer.parseInt(q.replaceAll(".*port=(\\d+).*", "$1")); new Thread(() -> { try { Thread.sleep(20); Socket s = new Socket("127.0.0.1", port); s.getOutputStream().write("wrong key\n".getBytes()); System.out.println(s.getInputStream().read() < 0 ? "  ok   without the key the TV gives nothing" : "  FAIL key"); s.close(); } catch (Exception e) { System.out.println("  (stranger did not get through)"); } }).start();
            TvHelper.serveOnce("" + port, q.replaceAll(".*key=", ""), () -> list); } catch (Exception e) { e.printStackTrace(); } }); side.start();
        check("installed there: the list arrives", "5:null".equals(got.poll(12, TimeUnit.SECONDS)) && tv.apps.hasList()); side.join(5000); check("and the TV closes the port", !side.isAlive());
        check("ready-made and own ids", tv.apps.onTv().toString().contains("\"id\":\"stremio\"") && tv.apps.onTv().toString().contains("\"id\":\"org.smarttube.beta\"") && tv.apps.onTv().toString().contains("\"id\":\"kodi\""));
        check("buttons take the color of the icon", near(tv.apps.find("stremio").color, 0xFF7B5BF5) < 60 && tv.apps.json(Arrays.asList(tv.apps.find("stremio"))).toString().contains("\"fromIcon\":true"));
        tv.apps.setColor("stremio", "#112233"); tv.apps.colorFromIcons(); check("a picked color wins over the icon", tv.apps.find("stremio").color == 0xFF112233); tv.apps.setColor("stremio", null);
        check("the list survives a restart", new Apps(c).hasList() && new Apps(c).onTv().length() == 5);
        check("ready-made apps that are not on the TV stay apart", names(tv.apps.notChosen()).equals("Disney+,Prime Video,Spotify,HBO Max,Apple TV,Plex,Twitch,"));
        ui(() -> tv.apps.addFromTv("gr.ert.tv", "ΕΡΤFLIX")); check("so does an app added from the list", near(tv.apps.find("gr.ert.tv").color, 0xFF00A0DC) < 40); ui(() -> tv.apps.addFromTv("org.xbmc.kodi", "Kodi")); ctl("{\"clear\":1}"); long h = System.nanoTime();
        check("an app from the list opens directly", open(tv, "gr.ert.tv").equals("ok") && tv.client().app().equals("gr.ert.tv") && System.nanoTime() - h < 2e9 && ctl("{}").contains("\"log\": [\"link:tapremotetv://open?app=gr.ert.tv\"]"));
        ctl("{\"clear\":1}"); check("so does Kodi, which has no link", open(tv, "kodi").equals("ok") && tv.client().app().equals("org.xbmc.kodi"));
        ctl("{\"clear\":1}"); check("YouTube goes to SmartTube Beta through the TV's own launcher", open(tv, "youtube").equals("ok") && ctl("{}").contains("[\"link:tapremotetv://open?app=org.smarttube.beta\"]"));
        ctl("{\"clear\":1}"); check("Stremio keeps its own link", open(tv, "stremio").equals("ok") && ctl("{}").contains("[\"link:stremio:///\"]"));
        ctl("{\"helper\":false,\"clear\":1}"); check("removed from the TV again: YouTube still works", open(tv, "youtube").equals("ok") && !ctl("{}").contains("toast:") && !ctl("{}").contains("chooser"));

        tv.key(3, RemoteClient.SHORT); soon(2000, () -> tv.client().app().contains("launcherx"));
        ctl("{\"hangup\":true,\"clear\":1}"); check("the same when the TV hangs up on it", open(tv, "youtube").equals("ok") && soon(3000, () -> tv.client() != null && tv.client().app().equals("org.smarttube.beta")) && !ctl("{}").contains("chooser"));
        ui(() -> tv.apps.addFromTv("org.example.radio", "Ράδιο")); check("an app without a link still gets there through its store page", open(tv, "org.example.radio").equals("ok") && tv.client().app().equals("org.example.radio"));
        check("an app that is not on the TV is not called a Wi-Fi problem", open(tv, "plex").contains("did not open Plex")); ctl("{\"hangup\":false}");

        // ---- Handing the app to the TV ----
        byte[] apk = java.nio.file.Files.readAllBytes(new File("assets/latin.woff2").toPath()); List<Boolean> dl = Collections.synchronizedList(new ArrayList<>());
        ServerSocket busy = new ServerSocket(8123); FileServer fs = new FileServer(new File("assets/latin.woff2"), "TapRemote.apk", 8123, dl::add);
        java.net.HttpURLConnection u = (java.net.HttpURLConnection) new java.net.URL("http://127.0.0.1:" + fs.port() + "/tv.apk").openConnection(java.net.Proxy.NO_PROXY);
        byte[] back = u.getInputStream().readAllBytes(); soon(500, () -> dl.size() == 2);
        check("the TV gets the whole file, even when the first port is taken", fs.port() == 8124 && Arrays.equals(apk, back) && u.getContentType().contains("package-archive") && dl.equals(Arrays.asList(false, true)));
        fs.close(); busy.close();
        check("and nothing is offered afterwards", soon(2000, () -> { try { new Socket("127.0.0.1", 8124).close(); return false; } catch (IOException e) { return true; } }));

        ui(tv::release); check("connection closes when nothing needs it", soon(4000, () -> ctl("{}") != null && tv.client() == null));
        c.nsd.name = "Living room"; c.nsd.host = "127.0.0.1"; c.getSharedPreferences("tv", 0).edit().putString("host", "127.0.0.77").apply();
        check("home-screen tap works from cold, even after the TV's address changed", open(tv, "netflix").equals("ok") && "127.0.0.1".equals(tv.host()));
        check("and lets go again", soon(4000, () -> tv.client() == null));

        ctl("{\"forget\":1}"); c.nsd.name = null; ui(tv::hold);
        check("a TV that forgot the phone asks for pairing", soon(12000, () -> tv.status() == Tv.Status.UNPAIRED));
        check("and an app tap says so", open(tv, "netflix").contains("paired again"));
        c.getSharedPreferences("tv", 0).edit().putString("host", "127.0.0.77").apply(); ui(tv::reconnect);
        check("missing TV shows as not reachable", soon(15000, () -> tv.status() == Tv.Status.OFFLINE));
        check("simulated TV saw no malformed message", !ctl("{}").contains("ASSERT"));
        Set<String> low = new TreeSet<>(); for (Apps.App x : tv.apps.notChosen()) { double[] l = new double[2]; int i = 0; for (int k : new int[]{x.color, x.ink()}) { double v = 0; double[] w = {.2126, .7152, .0722}; int[] ch = {k >> 16 & 255, k >> 8 & 255, k & 255}; for (int j = 0; j < 3; j++) { double q = ch[j] / 255.0; v += w[j] * (q <= .03928 ? q / 12.92 : Math.pow((q + .055) / 1.055, 2.4)); } l[i++] = v; } double ct = (Math.max(l[0], l[1]) + .05) / (Math.min(l[0], l[1]) + .05); if (ct < 4) low.add(x.name + String.format(" %.1f", ct)); }
        check("button names are readable on their colors " + low, low.isEmpty());
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED"); System.exit(fails);
    }
}
