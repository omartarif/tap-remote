package app.tapremote;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import app.tapremote.core.AppLauncher;
import app.tapremote.core.HungUpException;
import app.tapremote.core.Identity;
import app.tapremote.core.NotPairedException;
import app.tapremote.core.PairingClient;
import app.tapremote.core.RemoteClient;
import app.tapremote.core.TextMirror;
import app.tapremote.core.TvHelper;
import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** The one TV this app controls: its address, the live connection, and everything that happens over it. */
final class Tv {
    enum Status { NO_TV, CONNECTING, READY, UNPAIRED, OFFLINE }

    interface Done {
        /** Called on the main thread. The error is null when the app opened. */
        void onDone(String error);
    }

    interface PairStep {
        /** Called on the main thread. */
        void onStep(boolean ok, String error);
    }

    private static Tv instance;

    static synchronized Tv get(Context c) {
        if (instance == null) instance = new Tv(c.getApplicationContext());
        return instance;
    }

    final Apps apps;
    private final Context context;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newSingleThreadExecutor(); // connecting, pairing, opening apps
    private final ExecutorService keys = Executors.newSingleThreadExecutor(); // key presses, never held up by the above
    private final ExecutorService typing = Executors.newSingleThreadExecutor(); // waits for the TV after each edit
    private final Set<Integer> down = Collections.synchronizedSet(new HashSet<Integer>()); // keys held on the TV
    private final AtomicReference<String> wanted = new AtomicReference<String>();
    private TextMirror mirror; // Only used on the typing thread, like the next one.
    private RemoteClient mirrorOf;
    private final AtomicInteger launchTurn = new AtomicInteger();
    /** Held while the connection and its status change together. */
    private final Object swap = new Object();
    private volatile RemoteClient client;
    private volatile Status status;
    private volatile String opening = "";
    private volatile PairingClient pairing;
    /** True while the person is picking or pairing a TV, so that retries do not get in the way. */
    volatile boolean choosing;
    private Runnable watcher;
    private int holds, retries;

    private Tv(Context c) {
        context = c;
        prefs = c.getSharedPreferences("tv", Context.MODE_PRIVATE);
        apps = new Apps(c);
        status = host() == null ? Status.NO_TV : Status.CONNECTING;
        if (apps.needsIconColors()) {
            work.execute(new Runnable() {
                @Override public void run() {
                    apps.colorFromIcons();
                    changed();
                }
            });
        }
    }

    String host() { return prefs.getString("host", null); }
    String name() { return prefs.getString("name", "TV"); }
    Status status() { return status; }
    String opening() { return opening; }
    RemoteClient client() { return status == Status.READY ? client : null; }

    void watch(Runnable r) { watcher = r; }

    private final Runnable tell = new Runnable() {
        @Override public void run() { if (watcher != null) watcher.run(); }
    };

    private void changed() {
        main.removeCallbacks(tell);
        main.post(tell);
    }

    private void set(Status s) {
        status = s;
        changed();
    }

    // ---- Keeping the connection open while a screen needs it ----

    void hold() {
        holds++;
        main.removeCallbacks(letGo);
        retries = 0;
        reconnect();
    }

    void release() {
        holds--;
        main.postDelayed(letGo, 2000);
    }

    private final Runnable letGo = new Runnable() {
        @Override public void run() {
            if (holds > 0) return;
            main.removeCallbacks(retry);
            work.execute(new Runnable() {
                @Override public void run() {
                    drop();
                    if (status == Status.READY) status = Status.CONNECTING;
                }
            });
        }
    };

    private final Runnable retry = new Runnable() {
        @Override public void run() { if (holds > 0 && !choosing) reconnect(); }
    };

    void reconnect() {
        if (host() == null) {
            set(Status.NO_TV);
            return;
        }
        work.execute(new Runnable() {
            @Override public void run() {
                try {
                    connect();
                } catch (IOException e) {
                    // The status says it all.
                }
            }
        });
    }

    private void drop() {
        RemoteClient c = client;
        client = null;
        if (c != null) c.close();
    }

    private final RemoteClient.Listener listener = new RemoteClient.Listener() {
        @Override public void onChanged() {
            RemoteClient c = client;
            if (c != null) apps.seen(c.app());
            changed();
        }

        @Override public void onClosed(final RemoteClient c) {
            main.post(new Runnable() {
                @Override public void run() {
                    synchronized (swap) {
                        if (client != c) return; // A new connection has already taken its place.
                        client = null;
                        if (holds > 0) set(Status.CONNECTING);
                    }
                    if (holds > 0) main.postDelayed(retry, 600);
                }
            });
        }
    };

    /** Work thread only. Returns a live connection or throws, leaving the status set either way. */
    private RemoteClient connect() throws IOException {
        RemoteClient c = client;
        if (c != null && !c.isClosed()) return c;
        String host = host();
        if (host == null) {
            set(Status.NO_TV);
            throw new IOException("No TV chosen yet");
        }
        if (status != Status.OFFLINE) set(Status.CONNECTING);
        try {
            try {
                c = open(host);
            } catch (NotPairedException e) {
                // A router can hand the TV's old address to another device, so look before giving up.
                String now = lookUp(name());
                if (now == null || now.equals(host)) throw e;
                c = open(now);
                prefs.edit().putString("host", now).apply();
            } catch (IOException e) {
                String now = lookUp(name());
                if (now == null) throw e;
                c = open(now);
                prefs.edit().putString("host", now).apply();
            }
        } catch (NotPairedException e) {
            set(Status.UNPAIRED);
            throw e;
        } catch (IOException e) {
            set(Status.OFFLINE);
            main.removeCallbacks(retry);
            main.postDelayed(retry, Math.min(20000, 2000L << Math.min(retries++, 4)));
            throw e;
        }
        synchronized (swap) {
            client = c;
            status = Status.READY;
        }
        if (c.isClosed()) {
            client = null;
            set(Status.CONNECTING);
            main.removeCallbacks(retry);
            main.postDelayed(retry, 1500);
            throw new IOException("Lost the connection to the TV");
        }
        retries = 0;
        apps.seen(c.app());
        set(Status.READY);
        return c;
    }

    private RemoteClient open(String host) throws IOException {
        try {
            RemoteClient c = RemoteClient.connect(me(), host, RemoteClient.PORT, prefs.getString("key", null), listener);
            prefs.edit().putString("key", c.fingerprint).apply();
            return c;
        } catch (GeneralSecurityException e) {
            throw new IOException("This phone could not make a secure connection", e);
        }
    }

    private Identity me() throws GeneralSecurityException, IOException { return Identity.load(file("identity")); }

    private File file(String name) { return new File(context.getFilesDir(), name); }

    /**
     * Who this phone is when it pairs. A phone that still has the name all installs used to share gets one of its own,
     * but keeps the old one, which may still work, until the new pairing has succeeded.
     */
    private Identity pairingIdentity() throws GeneralSecurityException, IOException {
        Identity now = me();
        return now.hasOwnName() ? now : Identity.load(file("identity.next"));
    }

    private void keepPairingIdentity() throws IOException {
        File next = file("identity.next");
        if (next.exists() && !next.renameTo(file("identity"))) throw new IOException("Could not save the pairing key");
    }

    /** Asks the network where the TV with this name is now. Null if it does not show up within 5 seconds. */
    private String lookUp(final String name) {
        final AtomicReference<String> at = new AtomicReference<String>();
        final CountDownLatch got = new CountDownLatch(1);
        final TvFinder finder = new TvFinder(context, new TvFinder.Found() {
            @Override public void onFound(String n, String host) {
                if (!n.equals(name)) return;
                at.set(host);
                got.countDown();
            }
        });
        main.post(new Runnable() {
            @Override public void run() { finder.start(); }
        });
        try {
            got.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        main.post(new Runnable() {
            @Override public void run() { finder.stop(); }
        });
        return at.get();
    }

    // ---- Pairing ----

    void startPairing(final String host, final PairStep step) {
        work.execute(new Runnable() {
            @Override public void run() {
                stopPairing();
                String error = null;
                try {
                    String phone = Build.MODEL == null ? "Phone" : Build.MODEL;
                    pairing = new PairingClient(pairingIdentity(), host, PairingClient.PORT, phone + " (Tap Remote)");
                } catch (IOException e) {
                    error = "No answer from the TV at " + host + ". Check that it is on and on the same Wi-Fi as this phone.";
                } catch (GeneralSecurityException e) {
                    error = "This phone could not make a secure connection.";
                }
                report(step, error);
            }
        });
    }

    void finishPairing(final String host, final String name, final String code, final PairStep step) {
        work.execute(new Runnable() {
            @Override public void run() {
                PairingClient p = pairing;
                String error = null;
                try {
                    if (p == null) {
                        error = "The code has expired. Go back and choose the TV again.";
                    } else if (!p.finish(code)) {
                        error = "That code does not match. Check the TV and type it again.";
                    } else {
                        pairing = null;
                        drop();
                        keepPairingIdentity();
                        // Pairing the same TV again keeps what is known about its apps.
                        if (!name.equals(prefs.getString("name", null)) && !host.equals(host())) apps.forgetTv();
                        prefs.edit().putString("host", host).putString("name", name).remove("key").apply();
                        status = Status.CONNECTING;
                    }
                } catch (IOException e) {
                    pairing = null;
                    error = "The code has expired. Go back and choose the TV again.";
                } catch (GeneralSecurityException e) {
                    error = "This phone could not make a secure connection.";
                }
                report(step, error);
                if (error == null) {
                    // The TV can need a moment before it accepts the phone it has just paired with.
                    for (int i = 0; i < 3; i++) {
                        try {
                            connect();
                            return;
                        } catch (IOException e) {
                            pause(800);
                        }
                    }
                }
            }
        });
    }

    void stopPairing() {
        PairingClient p = pairing;
        pairing = null;
        if (p != null) p.close();
    }

    private void report(final PairStep step, final String error) {
        main.post(new Runnable() {
            @Override public void run() { step.onStep(error == null, error); }
        });
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ---- Controlling the TV ----

    void key(final int code, final int how) {
        if (how == RemoteClient.HOLD) down.add(code);
        // Already let go, for example because the app went to the background with a finger on the button.
        if (how == RemoteClient.LET_GO && !down.remove(code)) return;
        keys.execute(new Runnable() {
            @Override public void run() {
                RemoteClient c = client;
                if (c == null) return;
                try {
                    c.key(code, how);
                } catch (IOException e) {
                    c.close();
                }
            }
        });
    }

    /** Lets go of every key that is still held down on the TV. */
    void letGoOfKeys() {
        for (Integer code : down.toArray(new Integer[0])) key(code, RemoteClient.LET_GO);
    }

    /** Makes the TV's open text box hold this text. Edits that pile up while the TV is busy become one. */
    void write(String text) {
        wanted.set(text);
        typing.execute(new Runnable() {
            @Override public void run() {
                RemoteClient c = client;
                String text = wanted.getAndSet(null);
                if (c == null || text == null) return;
                if (mirror == null || mirrorOf != c) {
                    mirror = new TextMirror(c);
                    mirrorOf = c;
                }
                try {
                    mirror.set(text);
                } catch (IOException e) {
                    c.close();
                }
            }
        });
    }

    /** Presses Enter on the TV, after everything typed so far has arrived. */
    void enter() {
        typing.execute(new Runnable() {
            @Override public void run() { key(66, RemoteClient.SHORT); }
        });
    }

    /** Types at the cursor on the TV, for apps that do not report their text boxes. */
    void type(final String text) {
        keys.execute(new Runnable() {
            @Override public void run() {
                RemoteClient c = client;
                if (c == null || text.length() == 0) return;
                try {
                    c.text(text);
                } catch (IOException e) {
                    c.close();
                }
            }
        });
    }

    /** Opens an app on the TV. A newer request replaces one that is still running. Main thread only. */
    void open(final String id, final Done done) {
        final Apps.App app = apps.find(id);
        if (app == null) {
            if (done != null) done.onDone("That app no longer has a button. Open Tap Remote to add it again.");
            return;
        }
        final int turn = launchTurn.incrementAndGet();
        opening = id;
        // Keeps the connection up until the app has opened, even if the screen that asked is already gone.
        hold();
        work.execute(new Runnable() {
            @Override public void run() {
                String error = null;
                try {
                    AppLauncher.Result r = tryLinks(apps.links(app), app.packages, apps.provenLink(app), turn);
                    if (r.provenLink != null) apps.worked(app, r.provenLink);
                    if (r.storePage) {
                        error = "The TV shows " + app.name + " in the Play Store. Press OK on Open there, this one time. Next time the button does it for you.";
                    } else if (!r.ok) {
                        error = "The TV did not open " + app.name + ". Check that it is installed there."
                                + (apps.storeOnly(app) ? " An app from outside the Play Store needs Tap Remote on the TV too: Edit, then Show all." : "");
                    }
                } catch (NotPairedException e) {
                    error = name() + " needs to be paired again. Open Tap Remote.";
                } catch (IOException e) {
                    error = "Could not reach " + name() + ". Check that the phone is on the same Wi-Fi.";
                }
                final String problem = error;
                main.post(new Runnable() {
                    @Override public void run() {
                        release();
                        if (turn != launchTurn.get()) return;
                        opening = "";
                        changed();
                        if (done != null) done.onDone(problem);
                    }
                });
            }
        });
    }

    /** Plays a YouTube link on the TV, in SmartTube or the YouTube app. Main thread only. */
    void play(final String link, final Done done) {
        final int turn = launchTurn.incrementAndGet();
        opening = "";
        hold();
        work.execute(new Runnable() {
            @Override public void run() {
                String error = null;
                try {
                    // The link counts as proven: once the TV has taken it, the video is only slow to start.
                    if (!tryLinks(Collections.singletonList(link), apps.find("youtube").packages, link, turn).ok) {
                        error = "The TV did not open the video. Check that SmartTube or YouTube is installed there.";
                    }
                } catch (NotPairedException e) {
                    error = name() + " needs to be paired again. Open Tap Remote.";
                } catch (IOException e) {
                    error = "Could not reach " + name() + ". Check that the phone is on the same Wi-Fi.";
                }
                final String problem = error;
                main.post(new Runnable() {
                    @Override public void run() {
                        release();
                        if (turn == launchTurn.get()) done.onDone(problem);
                    }
                });
            }
        });
    }

    /** Work thread only. Opens the app, carrying on with the next link when the TV hangs up on one. */
    private AppLauncher.Result tryLinks(List<String> links, List<String> packages, String proven, final int turn) throws IOException {
        while (true) {
            RemoteClient c = connect();
            if (links.isEmpty()) return AppLauncher.Result.FAILED;
            try {
                return AppLauncher.open(c, links, packages, proven, new AppLauncher.Cancel() {
                    @Override public boolean cancelled() { return turn != launchTurn.get(); }
                });
            } catch (HungUpException e) {
                // A link that has worked before gets a second chance: then it was more likely the network.
                boolean again = e.link.equals(proven);
                links = links.subList(links.indexOf(e.link) + (again ? 0 : 1), links.size());
                if (again) proven = null;
                pause(500);
            }
        }
    }

    /** Asks this app's copy on the TV for the list of apps. Reports the number of apps, or -1 if it is not installed there. */
    void readApps(final Listed done) {
        hold();
        work.execute(new Runnable() {
            @Override public void run() {
                int count = 0;
                String error = null;
                try {
                    String list = TvHelper.fetchApps(connect(), new AppLauncher.Cancel() {
                        @Override public boolean cancelled() { return false; }
                    });
                    count = list == null ? -1 : apps.setInstalled(list);
                } catch (HungUpException e) {
                    // Nothing on the TV opens our link, so the app is not there. If the TV is really gone, connecting shows it.
                    count = -1;
                    pause(500);
                    try {
                        connect();
                    } catch (IOException gone) {
                        error = "Could not reach " + name() + ". Check that the phone is on the same Wi-Fi.";
                    }
                } catch (NotPairedException e) {
                    error = name() + " needs to be paired again.";
                } catch (IOException e) {
                    error = "Could not reach " + name() + ". Check that the phone is on the same Wi-Fi.";
                }
                final int n = count;
                final String problem = error;
                main.post(new Runnable() {
                    @Override public void run() {
                        release();
                        changed();
                        done.onListed(n, problem);
                    }
                });
            }
        });
    }

    interface Listed {
        /** Called on the main thread. */
        void onListed(int count, String error);
    }

    /** Opens an address on the TV, without checking what comes up. */
    void link(final String url) {
        keys.execute(new Runnable() {
            @Override public void run() {
                RemoteClient c = client;
                if (c == null) return;
                try {
                    c.link(url);
                } catch (IOException e) {
                    c.close();
                }
            }
        });
    }
}
