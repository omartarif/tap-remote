package app.tapremote.core;

import java.io.IOException;
import java.util.List;

/**
 * Opens an app on the TV and checks that it really opened.
 *
 * Each app has a list of links to try. "store:package" is the last resort for an app without a link of its
 * own: it opens the app's Play Store page and presses the button that is selected there, which is Open.
 * Plain "market://launch?id=" links stopped working for many apps with Play Store 52.6 (August 2026).
 */
public final class AppLauncher {
    /** Shows an app's store page without pressing anything. */
    public static final String PAGE = "page:";
    private static final String STORE = "com.android.vending";

    // Screens that can come to the front on the way to an app without being the app.
    private static final String[] NOT_AN_APP = {
        "com.android.", "android", "com.google.android.apps.tv.launcherx", "com.google.android.tvlauncher",
        "com.google.android.katniss", "com.google.android.tungsten", "com.google.android.inputmethod",
        "app.tapremote", "com.google.android.tv.remote", "com.google.android.tvrecommendations", "com.google.android.gms", "com.google.android.apps.mediashell",
    };

    public static final class Result {
        public static final Result FAILED = new Result(false, null);
        public final boolean ok;
        /** The link that was seen to work, or null if the TV never confirmed it. */
        public final String provenLink;
        /** The app's store page is open and the person has to press the button on it. */
        public final boolean storePage;

        Result(boolean ok, String provenLink) { this(ok, provenLink, false); }

        Result(boolean ok, String provenLink, boolean storePage) {
            this.ok = ok;
            this.provenLink = provenLink;
            this.storePage = storePage;
        }
    }

    public interface Cancel {
        boolean cancelled();
    }

    // Not final so that the tests can shorten them.
    public static long confirmMs = 9000, marketMs = 6000, wakeMs = 3000, powerMs = 6000, settleMs = 1500, firstReportMs = 700;

    private AppLauncher() {}

    public static Result open(final RemoteClient tv, List<String> links, final List<String> packages, String provenLink,
            final Cancel cancel) throws IOException {
        wake(tv, cancel);
        // The TV names the open app right after connecting. Give that a moment, or the first report could be
        // mistaken for the app we asked for.
        tv.await(new RemoteClient.Check() {
            @Override public boolean ok() { return tv.app().length() > 0 || cancel.cancelled(); }
        }, firstReportMs);
        final String before = tv.app();
        boolean tellsApps = before.length() > 0;
        boolean accepted = false;
        for (final String link : links) {
            if (cancel.cancelled()) return new Result(false, null);
            // The TV took an earlier link without complaint, so the app may still be starting. A web link now could
            // bring up "open with" and a browser on top of it.
            if (accepted && link.startsWith("http")) continue;
            final int errors = tv.linkErrors();
            if (link.startsWith(PAGE)) {
                if (showStorePage(tv, link.substring(PAGE.length()), cancel)) return new Result(false, null, true);
                if (tv.isClosed()) throw new HungUpException(link);
                continue;
            }
            if (link.startsWith("store:")) {
                if (!openStorePage(tv, link.substring(6), cancel)) continue;
            } else {
                tv.link(link);
            }
            RemoteClient.Check settled = new RemoteClient.Check() {
                @Override public boolean ok() {
                    return cancel.cancelled() || tv.linkErrors() > errors || isOpen(tv.app(), before, packages);
                }
            };
            tv.await(settled, link.startsWith("market:") ? marketMs : confirmMs);
            if (cancel.cancelled()) return new Result(false, null);
            // If it was open to begin with, that says nothing about the link.
            if (isOpen(tv.app(), before, packages)) return new Result(true, isOpen(before, before, packages) ? null : link);
            if (tv.isClosed()) throw new HungUpException(link);
            if (tv.linkErrors() > errors) continue;
            // No refusal and no confirmation. If this TV never says which app is open, or this link has worked
            // before, the app is most likely just slow. Trying another link now could throw the person back out.
            if (!tellsApps && tv.app().length() == 0) return new Result(true, null);
            if (link.equals(provenLink) || link.startsWith(TvHelper.OPEN)) return new Result(true, null);
            accepted = true;
        }
        return new Result(false, null);
    }

    static void wake(final RemoteClient tv, final Cancel cancel) throws IOException {
        if (tv.isOn()) return;
        RemoteClient.Check on = new RemoteClient.Check() {
            @Override public boolean ok() { return tv.isOn() || cancel.cancelled(); }
        };
        tv.key(RemoteClient.KEY_WAKEUP, RemoteClient.SHORT);
        if (!tv.await(on, wakeMs)) {
            tv.key(RemoteClient.KEY_POWER, RemoteClient.SHORT);
            tv.await(on, powerMs);
        }
        pause(tv, settleMs, cancel);
    }

    private static boolean showStorePage(final RemoteClient tv, String pkg, final Cancel cancel) throws IOException {
        tv.link("market://details?id=" + pkg);
        boolean shown = tv.await(new RemoteClient.Check() {
            @Override public boolean ok() { return cancel.cancelled() || STORE.equals(tv.app()); }
        }, marketMs);
        return shown && !cancel.cancelled();
    }

    private static boolean openStorePage(final RemoteClient tv, String pkg, final Cancel cancel) throws IOException {
        if (!showStorePage(tv, pkg, cancel)) return false;
        pause(tv, settleMs, cancel);
        if (cancel.cancelled() || !STORE.equals(tv.app())) return false;
        tv.key(RemoteClient.KEY_OK, RemoteClient.SHORT);
        return true;
    }

    private static void pause(RemoteClient tv, long ms, final Cancel cancel) {
        tv.await(new RemoteClient.Check() {
            @Override public boolean ok() { return cancel.cancelled(); }
        }, ms);
    }

    static boolean isOpen(String now, String before, List<String> packages) {
        for (String p : packages) if (now.equals(p) || now.startsWith(p + ".")) return true;
        // Another real app took the link, for example SmartTube opening a YouTube link.
        return before.length() > 0 && !now.equals(before) && isRealApp(now);
    }

    /** False for the home screen, the store, keyboards, browsers and other system screens. */
    public static boolean isRealApp(String pkg) {
        if (pkg.length() == 0 || pkg.contains("browser") || pkg.contains("launcher")) return false;
        for (String s : NOT_AN_APP) if (pkg.equals(s) || (s.endsWith(".") ? pkg.startsWith(s) : pkg.startsWith(s + "."))) return false;
        return true;
    }
}
