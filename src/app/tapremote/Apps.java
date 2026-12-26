package app.tapremote;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;
import app.tapremote.core.AppLauncher;
import app.tapremote.core.MainColor;
import app.tapremote.core.TvHelper;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The apps with a button, in the order the person chose, plus the ready-made ones they can add. */
final class Apps {
    static final class App {
        final String id, name;
        final int color;
        final List<String> links = new ArrayList<String>();
        final List<String> packages = new ArrayList<String>();

        App(String id, String name, String color, String links, String packages) {
            this.id = id;
            this.name = name;
            this.color = Color.parseColor(color);
            for (String s : links.split(" ")) if (s.length() > 0) this.links.add(s);
            for (String s : packages.split(" ")) if (s.length() > 0) this.packages.add(s);
        }

        /** The same app with another color. */
        private App(App a, int color) {
            id = a.id;
            name = a.name;
            this.color = color;
            links.addAll(a.links);
            packages.addAll(a.packages);
        }

        int ink() { return MainColor.ink(color); }

        JSONObject json() throws JSONException {
            return new JSONObject().put("id", id).put("name", name)
                    .put("color", hex(color)).put("ink", hex(ink())).put("packages", new JSONArray(packages));
        }

        static String hex(int c) { return String.format("#%06X", c & 0xFFFFFF); }
    }

    // SmartTube answers YouTube links in place of the YouTube app. It only opens quietly when the link ends in ".com":
    // a bare "vnd.youtube://" brings up "Can't process intent" on the TV. An https link is no good either, because the
    // TV then asks which browser to use.
    private static final String SMARTTUBE_LINK = "vnd.youtube://www.youtube.com";
    private static final String OFFICIAL_YOUTUBE = "com.google.android.youtube.tv";

    // Links that open the app itself. Checked against the Home Assistant list of Android TV links, December 2026.
    private static final App[] READY = {
        new App("stremio", "Stremio", "#6C4BD8", "stremio:///", "com.stremio"),
        new App("netflix", "Netflix", "#B4232C", "netflix:// https://www.netflix.com/title", "com.netflix.ninja"),
        new App("youtube", "YouTube", "#EDEFF3", SMARTTUBE_LINK, OFFICIAL_YOUTUBE + " org.smarttube app.smarttube com.teamsmart.videomanager com.liskovsoft"),
        new App("disney", "Disney+", "#1D4FA8", "https://www.disneyplus.com", "com.disney.disneyplus"),
        new App("prime", "Prime Video", "#1C7FA6", "https://app.primevideo.com", "com.amazon.amazonvideo"),
        new App("spotify", "Spotify", "#2C8C57", "spotify://", "com.spotify"),
        new App("hbomax", "HBO Max", "#4A3A78", "https://play.hbomax.com hbomax://deeplink", "com.wbd.stream com.hbo"),
        new App("appletv", "Apple TV", "#545D6B", "https://tv.apple.com", "com.apple.atve"),
        new App("plex", "Plex", "#E0A526", "plex://", "com.plexapp"),
        new App("twitch", "Twitch", "#7E57C2", "twitch://home", "tv.twitch"),
        new App("kodi", "Kodi", "#2E86AB", "", "org.xbmc.kodi"),
    };
    // The same apps under the name they have in the phone's Play Store.
    private static final String[][] PHONE_NAMES = {
        {"com.netflix.mediaclient", "netflix"}, {"com.google.android.youtube", "youtube"}, {"com.amazon.avod.thirdpartyclient", "prime"},
    };
    private static final String FIRST = "stremio netflix youtube disney prime spotify";
    private static final String[] PALETTE = {"#A8562F", "#3E7C6B", "#8A3F6B", "#4C6FB1", "#7A7033", "#96484E"};

    private final SharedPreferences prefs;
    /** The list this app's copy on the TV sent, with names and icons. Kept in a file because of the icons. */
    private final File listFile;
    private JSONArray installed;
    private int stamp;

    Apps(Context c) {
        prefs = c.getSharedPreferences("apps", Context.MODE_PRIVATE);
        listFile = new File(c.getFilesDir(), "tvapps.json");
        try {
            installed = listFile.exists() ? new JSONArray(new String(readFile(listFile), "UTF-8")) : null;
        } catch (IOException e) {
            installed = null;
        } catch (JSONException e) {
            installed = null;
        }
    }

    private static byte[] readFile(File f) throws IOException {
        DataInputStream in = new DataInputStream(new FileInputStream(f));
        try {
            byte[] b = new byte[(int) f.length()];
            in.readFully(b);
            return b;
        } finally {
            in.close();
        }
    }

    /** Saves the list from the TV. Returns how many apps it has. */
    synchronized int setInstalled(String json) throws IOException {
        try {
            JSONArray l = new JSONArray(json);
            // Checks the whole list before any of it is used.
            for (int i = 0; i < l.length(); i++) if (l.getJSONObject(i).getString("package").length() + l.getJSONObject(i).getString("name").length() < 2) throw new JSONException("empty");
            FileOutputStream out = new FileOutputStream(listFile);
            try {
                out.write(l.toString().getBytes("UTF-8"));
            } finally {
                out.close();
            }
            installed = l;
            stamp++;
            colorFromIcons();
            return l.length();
        } catch (JSONException e) {
            throw new IOException("The TV sent a list this app cannot read", e);
        }
    }

    synchronized boolean hasList() { return installed != null; }

    /** Changes whenever onTv() would give something new. */
    synchronized int stamp() { return stamp; }

    private List<String> installedPackages() {
        List<String> out = new ArrayList<String>();
        for (int i = 0; installed != null && i < installed.length(); i++) out.add(installed.optJSONObject(i).optString("package"));
        return out;
    }

    /** Apps known to be on the TV, each with the id its button has or would have. */
    synchronized JSONArray onTv() throws JSONException {
        JSONArray out = new JSONArray();
        if (installed != null) {
            for (int i = 0; i < installed.length(); i++) {
                JSONObject o = installed.getJSONObject(i);
                out.put(new JSONObject().put("package", o.getString("package")).put("name", o.getString("name"))
                        .put("icon", o.optString("icon")).put("id", idFor(o.getString("package"))));
            }
            return out;
        }
        List<String> seen = new ArrayList<String>(prefs.getStringSet("seen", new HashSet<String>()));
        java.util.Collections.sort(seen);
        for (String pkg : seen) {
            if (!AppLauncher.isRealApp(pkg)) continue; // Noted down by an earlier version that knew fewer system screens.
            App known = find(idFor(pkg));
            out.put(new JSONObject().put("package", pkg).put("name", known == null ? "" : known.name).put("id", idFor(pkg)));
        }
        return out;
    }

    /** The ready-made entry for a package, or the package itself. SmartTube is always an app of its own. */
    private static String idFor(String pkg) {
        for (String[] n : PHONE_NAMES) if (pkg.equals(n[0])) return n[1];
        if (!isSmartTube(pkg)) for (App a : READY) if (matches(a, pkg)) return a.id;
        return pkg;
    }

    private static boolean matches(App a, String pkg) {
        for (String p : a.packages) if (pkg.equals(p) || pkg.startsWith(p + ".")) return true;
        return false;
    }

    synchronized List<App> chosen() {
        List<App> out = new ArrayList<App>();
        for (String id : prefs.getString("chosen", FIRST).split(" ")) {
            App a = find(id);
            if (a != null) out.add(a);
        }
        return out;
    }

    synchronized App find(String id) {
        for (App a : READY) if (a.id.equals(id)) return tinted(a);
        App a = own().get(id);
        return a == null ? null : tinted(a);
    }

    // ---- Colors: the one the person picked, else the main color of the icon, else the ready-made one ----

    private App tinted(App a) {
        String c = prefs.getString("color:" + a.id, prefs.getString("icon:" + a.id, null));
        return c == null ? a : new App(a, Color.parseColor(c));
    }

    /** Saves a color as #RRGGBB, or goes back to the automatic one with null. */
    synchronized void setColor(String id, String color) {
        if (color == null) prefs.edit().remove("color:" + id).apply();
        else if (color.matches("#[0-9A-Fa-f]{6}")) prefs.edit().putString("color:" + id, color).apply();
    }

    /** True when the list came from a version of this app that did not look at the icons yet. */
    synchronized boolean needsIconColors() { return installed != null && !prefs.getBoolean("iconColors", false); }

    /** Works out a color for every app on the TV's list. Takes a moment, so not for the main thread. */
    void colorFromIcons() {
        JSONArray l;
        synchronized (this) { l = installed; }
        SharedPreferences.Editor e = prefs.edit().putBoolean("iconColors", true);
        for (int i = 0; l != null && i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            int c = 0;
            try {
                byte[] png = Base64.decode(o.optString("icon"), Base64.DEFAULT);
                Bitmap b = png.length == 0 ? null : BitmapFactory.decodeByteArray(png, 0, png.length);
                if (b != null) {
                    int[] px = new int[b.getWidth() * b.getHeight()];
                    b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
                    c = MainColor.of(px);
                }
            } catch (RuntimeException notAPicture) {
                // This app keeps its other color.
            }
            if (c != 0) e.putString("icon:" + idFor(o.optString("package")), App.hex(c));
        }
        e.apply();
    }

    /** Apps the person added themselves, by id: from the TV's list, by package name, or by link. */
    private Map<String, App> own() {
        Map<String, App> out = new LinkedHashMap<String, App>();
        try {
            JSONArray l = new JSONArray(prefs.getString("own", "[]"));
            for (int i = 0; i < l.length(); i++) {
                JSONObject o = l.getJSONObject(i);
                String pkg = o.optString("package"), link = o.optString("link"), id = pkg.length() > 0 ? pkg : link;
                String color = PALETTE[(id.hashCode() & 0x7fffffff) % PALETTE.length];
                out.put(id, new App(id, o.getString("name"), color, isSmartTube(pkg) ? SMARTTUBE_LINK : link, pkg));
            }
        } catch (JSONException damaged) {
            // Start again with none.
        }
        return out;
    }

    /** Saves the order. Ids we do not know are dropped. */
    synchronized void choose(List<String> ids) {
        StringBuilder sb = new StringBuilder();
        for (String id : new java.util.LinkedHashSet<String>(ids)) if (find(id) != null) sb.append(sb.length() > 0 ? " " : "").append(id);
        prefs.edit().putString("chosen", sb.toString()).apply();
    }

    /** Adds a button for an app on the TV. Uses the ready-made entry if there is one. */
    synchronized void addFromTv(String pkg, String name) {
        add(idFor(pkg), "package", pkg, name);
    }

    /**
     * Adds a button from something the person typed or shared: a package name or a link that opens an app.
     * Returns false if it is neither.
     */
    synchronized boolean addByHand(String what, String name) {
        if (what.matches("[A-Za-z]\\w*(\\.\\w+)+")) {
            addFromTv(what, name);
            return true;
        }
        if (!what.matches("[A-Za-z][A-Za-z0-9+.-]*://\\S*") || what.startsWith("tapremote")) return false;
        add(what, "link", what, name);
        return true;
    }

    private void add(String id, String kind, String value, String name) {
        if (find(id) == null) {
            try {
                JSONArray l = new JSONArray(prefs.getString("own", "[]"));
                l.put(new JSONObject().put(kind, value).put("name", name));
                prefs.edit().putString("own", l.toString()).apply();
            } catch (JSONException e) {
                return;
            }
        }
        List<String> ids = new ArrayList<String>();
        for (App a : chosen()) ids.add(a.id);
        ids.add(id);
        choose(ids);
    }

    /** Remembers that an app is installed on the TV, because the TV showed it. */
    synchronized void seen(String pkg) {
        if (!AppLauncher.isRealApp(pkg)) return;
        Set<String> s = new HashSet<String>(prefs.getStringSet("seen", new HashSet<String>()));
        if (!s.add(pkg)) return;
        prefs.edit().putStringSet("seen", s).apply();
        stamp++;
    }

    synchronized void worked(App a, String link) { prefs.edit().putString("link:" + a.id, link).apply(); }

    synchronized String provenLink(App a) { return prefs.getString("link:" + a.id, null); }

    /** Links to try, best first. The store page route is only used for apps known to be on this TV. */
    synchronized List<String> links(App a) {
        List<String> out = new ArrayList<String>(a.links);
        Set<String> seen = prefs.getStringSet("seen", new HashSet<String>());
        if (a.id.equals("youtube") && seen.contains(OFFICIAL_YOUTUBE) && !anySmartTube(seen)) {
            out.clear();
            out.add("vnd.youtube://");
        }
        for (String pkg : seen) {
            for (String p : a.packages) {
                if (!pkg.equals(p) && !pkg.startsWith(p + ".")) continue;
                if (isSmartTube(pkg)) continue; // It is not in the Play Store.
                String market = "market://launch?id=" + pkg, store = "store:" + pkg;
                if (!out.contains(store)) out.add(store);
                if (!out.contains(market)) out.add(market);
            }
        }
        // Not seen on this TV yet: only show the store page, and leave pressing Open or Install to the person.
        if (out.isEmpty() && !a.packages.isEmpty()) out.add(AppLauncher.PAGE + a.packages.get(0));
        // A link that worked before goes first, unless a newer version of this app has dropped it.
        String proven = provenLink(a);
        if (proven != null && out.remove(proven)) out.add(0, proven);
        // This app's copy on the TV can open anything that is installed. It comes first for apps without a dependable
        // link of their own, and right after the app's own links for the others.
        String helper = helperLink(a);
        if (helper != null) {
            out.remove(helper);
            int own = 0;
            while (!a.links.contains(SMARTTUBE_LINK) && own < out.size() && a.links.contains(out.get(own))) own++;
            out.add(own, helper);
        }
        return out;
    }

    private String helperLink(App a) {
        String found = null;
        for (String pkg : installedPackages()) {
            if (!matches(a, pkg)) continue;
            if (found == null || isSmartTube(pkg)) found = pkg; // SmartTube takes the place of the YouTube app.
        }
        return found == null ? null : TvHelper.OPEN + found;
    }

    private static boolean isSmartTube(String pkg) {
        return pkg.startsWith("org.smarttube") || pkg.startsWith("app.smarttube") || pkg.startsWith("com.teamsmart.videomanager")
                || pkg.startsWith("com.liskovsoft.smart");
    }

    private static boolean anySmartTube(Set<String> pkgs) {
        for (String p : pkgs) if (isSmartTube(p)) return true;
        return false;
    }

    /** True for an app that can only be opened through its store page, which does not work for apps from elsewhere. */
    synchronized boolean storeOnly(App a) { return a.links.isEmpty() && helperLink(a) == null; }

    synchronized void forgetTv() {
        SharedPreferences.Editor e = prefs.edit().remove("seen"); // Buttons and picked colors stay.
        for (String k : prefs.getAll().keySet()) if (k.startsWith("link:") || k.startsWith("icon:")) e.remove(k);
        e.remove("iconColors");
        e.apply();
        installed = null;
        stamp++;
        listFile.delete();
    }

    synchronized JSONArray json(List<App> l) throws JSONException {
        JSONArray out = new JSONArray();
        for (App a : l) out.put(a.json().put("picked", prefs.contains("color:" + a.id)).put("fromIcon", prefs.contains("icon:" + a.id)));
        return out;
    }

    /** Ready-made apps that have no button now. With a list from the TV, only the ones that are not in it. */
    synchronized List<App> notChosen() {
        List<App> on = chosen(), out = new ArrayList<App>();
        for (App a : READY) {
            boolean has = false;
            for (String pkg : installed != null ? installedPackages() : prefs.getStringSet("seen", new HashSet<String>())) {
                if (idFor(pkg).equals(a.id)) has = true;
            }
            for (App b : on) if (a.id.equals(b.id)) has = true;
            if (!has) out.add(tinted(a));
        }
        return out;
    }
}
