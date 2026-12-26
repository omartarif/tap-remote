package app.tapremote;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.inputmethod.InputMethodManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import app.tapremote.core.AppLauncher;
import app.tapremote.core.RemoteClient;
import app.tapremote.core.FileServer;
import java.io.File;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The remote itself. The screen is assets/index.html; this class connects it to the TV. */
public final class MainActivity extends Activity {
    private static final int PAGE_COLOR = 0xFF1A2130;
    private WebView web;
    private Tv tv;
    private TvFinder finder;
    private boolean pageReady;
    private FileServer server;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        tv = Tv.get(this);
        getWindow().setStatusBarColor(PAGE_COLOR);
        getWindow().setNavigationBarColor(PAGE_COLOR);
        web = new WebView(this);
        web.setBackgroundColor(PAGE_COLOR);
        web.setVerticalScrollBarEnabled(false);
        web.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setTextZoom(100);
        web.setWebViewClient(new WebViewClient() {
            @SuppressWarnings("deprecation")
            @Override public boolean shouldOverrideUrlLoading(WebView v, String url) { return true; }
        });
        web.addJavascriptInterface(new Bridge(), "Native");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
        HomeScreen.refresh(this);
    }

    /** Another app shared something, for example the Play Store a page. */
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        passOnShared();
    }

    private void passOnShared() {
        Intent i = getIntent();
        if (!pageReady || i == null || !Intent.ACTION_SEND.equals(i.getAction())) return;
        String text = i.getStringExtra(Intent.EXTRA_TEXT), title = i.getStringExtra(Intent.EXTRA_SUBJECT);
        setIntent(new Intent(this, MainActivity.class)); // Only once.
        try {
            call("shared", new JSONObject().put("text", text == null ? "" : text).put("title", title == null ? "" : title));
        } catch (JSONException e) {
            // Cannot happen with these values.
        }
    }

    @Override protected void onStart() {
        super.onStart();
        tv.watch(new Runnable() {
            @Override public void run() { push(); }
        });
        tv.hold();
        push();
        call("resumed", "");
    }

    @Override protected void onStop() {
        super.onStop();
        tv.watch(null);
        tv.letGoOfKeys();
        tv.release();
        search(false);
        stopServing();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        web.destroy();
    }

    // The phone's volume buttons change the TV's volume while the remote is open.
    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if ((code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) && tv.client() != null) {
            tv.key(code, RemoteClient.SHORT);
            return true;
        }
        return super.onKeyDown(code, e);
    }

    @Override public boolean onKeyUp(int code, KeyEvent e) {
        if ((code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) && tv.client() != null) return true;
        return super.onKeyUp(code, e);
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        web.evaluateJavascript("window.goBack ? goBack() : false", new ValueCallback<String>() {
            @Override public void onReceiveValue(String handled) { if (!"true".equals(handled)) finish(); }
        });
    }

    private void call(String function, Object argument) {
        if (pageReady) web.evaluateJavascript(function + "(" + argument + ")", null);
    }

    private void push() {
        try {
            call("render", state());
        } catch (JSONException e) {
            // Cannot happen with these values.
        }
    }

    private JSONObject state() throws JSONException {
        RemoteClient c = tv.client();
        JSONObject o = new JSONObject();
        o.put("status", tv.status().name()).put("tv", tv.name()).put("opening", tv.opening());
        o.put("apps", tv.apps.json(tv.apps.chosen())).put("more", tv.apps.json(tv.apps.notChosen()));
        o.put("on", c != null && c.isOn());
        o.put("tile", RemoteTile.isAdded(this) ? "added" : RemoteTile.canAsk() ? "ask" : "byHand");
        o.put("fullList", tv.apps.hasList()).put("tvStamp", tv.apps.stamp()).put("version", version());
        String app = c == null ? "" : c.app();
        o.put("app", app).put("appIsReal", AppLauncher.isRealApp(app));
        if (c != null && c.volumeMax() > 0) o.put("volume", 100 * c.volume() / c.volumeMax()).put("muted", c.muted());
        RemoteClient.TextBox box = c == null ? null : c.textBox();
        if (box != null) o.put("box", new JSONObject().put("id", box.id).put("text", box.text).put("hint", box.hint).put("secret", box.secret));
        return o;
    }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    // ---- Handing this app to the TV ----

    private synchronized void stopServing() {
        if (server != null) server.close();
        server = null;
    }

    /** Starts offering the app to the TV and tells the page the address. Not for the main thread. */
    private synchronized void startServing() {
        String address = null;
        try {
            String ip = phoneAddress();
            if (server == null && ip != null) {
                server = new FileServer(new File(getApplicationInfo().sourceDir), "TapRemote.apk", 8123, new FileServer.Listener() {
                    @Override public void onDownload(final boolean finished) {
                        runOnUiThread(new Runnable() {
                            @Override public void run() { call("sent", finished); }
                        });
                    }
                });
            }
            if (ip != null) address = "http://" + ip + ":" + server.port() + "/tv.apk";
        } catch (IOException e) {
            // The page says that there is no address.
        }
        final String result = address == null ? "null" : JSONObject.quote(address);
        runOnUiThread(new Runnable() {
            @Override public void run() { call("servingAt", result); }
        });
    }

    /** This phone's address on the home network, or null without one. */
    private String phoneAddress() throws IOException {
        RemoteClient c = tv.client();
        if (c != null && c.phoneAddress() instanceof Inet4Address) return c.phoneAddress().getHostAddress();
        for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!n.isUp() || !n.getName().startsWith("wlan")) continue;
            for (InetAddress a : Collections.list(n.getInetAddresses())) if (a instanceof Inet4Address) return a.getHostAddress();
        }
        return null;
    }

    private void search(boolean on) {
        tv.choosing = on;
        if (finder != null) finder.stop();
        finder = null;
        if (!on) return;
        finder = new TvFinder(this, new TvFinder.Found() {
            @Override public void onFound(String name, String host) {
                try {
                    call("found", new JSONObject().put("name", name).put("host", host));
                } catch (JSONException e) {
                    // Cannot happen with these values.
                }
            }
        });
        finder.start();
    }

    private Tv.PairStep tell(final String function) {
        return new Tv.PairStep() {
            @Override public void onStep(boolean ok, String error) { call(function, ok ? "null" : JSONObject.quote(error)); }
        };
    }

    /** What the page can ask for. Calls arrive on a background thread. */
    public final class Bridge {
        @JavascriptInterface public void ready() {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    pageReady = true;
                    push();
                    passOnShared();
                }
            });
        }

        @JavascriptInterface public void key(int code, int how) { tv.key(code, how); }

        @JavascriptInterface public void type(String text) { tv.type(text); }

        /** The whole text of the open text box, after every change on the phone. */
        @JavascriptInterface public void write(String text) { tv.write(text); }

        @JavascriptInterface public void enter() { tv.enter(); }

        /**
         * Brings up the phone's keyboard for the box the page has just focused. A page can only do that itself right
         * after a touch, and here the TV asked for it. The page needs a moment to hand its box over, hence the tries.
         */
        @JavascriptInterface public void keyboard() {
            for (int wait : new int[] {60, 250, 600}) {
                web.postDelayed(new Runnable() {
                    @Override public void run() {
                        InputMethodManager m = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                        if (m == null || !web.hasWindowFocus()) return;
                        if (!web.hasFocus()) web.requestFocus();
                        m.showSoftInput(web, InputMethodManager.SHOW_IMPLICIT);
                    }
                }, wait);
            }
        }

        @JavascriptInterface public void tick() {
            runOnUiThread(new Runnable() {
                @Override public void run() { web.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); }
            });
        }

        @JavascriptInterface public void open(final String id) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    tv.open(id, new Tv.Done() {
                        @Override public void onDone(String error) { if (error != null) call("say", JSONObject.quote(error)); }
                    });
                }
            });
        }

        @JavascriptInterface public void reconnect() {
            runOnUiThread(new Runnable() {
                @Override public void run() { tv.reconnect(); }
            });
        }

        @JavascriptInterface public void search(final boolean on) {
            runOnUiThread(new Runnable() {
                @Override public void run() { MainActivity.this.search(on); }
            });
        }

        @JavascriptInterface public void pair(String host) { tv.startPairing(host, tell("codeShown")); }

        @JavascriptInterface public void code(String host, String name, String code) { tv.finishPairing(host, name, code, tell("codeChecked")); }

        @JavascriptInterface public void cancelPairing() { tv.stopPairing(); }

        @JavascriptInterface public void choose(final String idsJson) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    List<String> ids = new ArrayList<String>();
                    try {
                        JSONArray a = new JSONArray(idsJson);
                        for (int i = 0; i < a.length(); i++) ids.add(a.getString(i));
                    } catch (JSONException e) {
                        return;
                    }
                    tv.apps.choose(ids);
                    HomeScreen.refresh(MainActivity.this);
                    push();
                }
            });
        }

        /** The apps on the TV with their icons. Asked for separately because it is large. */
        @JavascriptInterface public String tvApps() {
            try {
                return tv.apps.onTv().toString();
            } catch (JSONException e) {
                return "[]";
            }
        }

        @JavascriptInterface public void addTvApp(final String pkg, final String name) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    tv.apps.addFromTv(pkg, name);
                    HomeScreen.refresh(MainActivity.this);
                    push();
                }
            });
        }

        /** Adds an app by package name or link. */
        @JavascriptInterface public void addByHand(final String what, final String name) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    if (!tv.apps.addByHand(what, name)) return;
                    HomeScreen.refresh(MainActivity.this);
                    push();
                }
            });
        }

        /** Sets a button's color as #RRGGBB. An empty color goes back to the automatic one. */
        @JavascriptInterface public void color(final String id, final String color) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    tv.apps.setColor(id, color.length() == 0 ? null : color);
                    HomeScreen.refresh(MainActivity.this);
                    push();
                }
            });
        }

        @JavascriptInterface public void readApps() {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    tv.readApps(new Tv.Listed() {
                        @Override public void onListed(int count, String error) {
                            HomeScreen.refresh(MainActivity.this); // The icons may have brought new colors.
                            call("listed", count + "," + (error == null ? "null" : JSONObject.quote(error)));
                        }
                    });
                }
            });
        }

        @JavascriptInterface public void serve() { startServing(); }

        @JavascriptInterface public void showDownloader() { tv.link("market://details?id=com.esaba.downloader"); }

        @JavascriptInterface public void addTile() {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    RemoteTile.ask(MainActivity.this, new RemoteTile.Result() {
                        @Override public void onResult(boolean added, boolean failed) {
                            push();
                            if (added) call("say", JSONObject.quote("Tap Remote is in Quick Settings. Swipe down from the top to use it."));
                            if (failed) call("tileByHand", "");
                        }
                    });
                }
            });
        }

        @JavascriptInterface public void pin(final String id) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    Apps.App a = tv.apps.find(id);
                    if (a != null && !HomeScreen.pin(MainActivity.this, a)) {
                        call("say", JSONObject.quote("This phone's home screen does not accept single icons. Use the Tap Remote widget instead."));
                    }
                }
            });
        }
    }
}
