package app.tapremote;

import android.app.Activity;
import android.app.PendingIntent;
import android.app.StatusBarManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** The Quick Settings tile. A tap opens the remote. */
public final class RemoteTile extends TileService {
    interface Result {
        void onResult(boolean added, boolean failed);
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("tile", Context.MODE_PRIVATE); }

    private static void added(Context c, boolean yes) { prefs(c).edit().putBoolean("added", yes).apply(); }

    static boolean isAdded(Context c) { return prefs(c).getBoolean("added", false); }

    /** Since Android 13 an app can ask to add its tile. Before that, people add it themselves. */
    static boolean canAsk() { return Build.VERSION.SDK_INT >= 33; }

    static void ask(final Activity a, final Result r) {
        StatusBarManager bar = canAsk() ? a.getSystemService(StatusBarManager.class) : null;
        if (bar == null) {
            r.onResult(false, true);
            return;
        }
        try {
            bar.requestAddTileService(new ComponentName(a, RemoteTile.class), a.getString(R.string.app), Icon.createWithResource(a, R.drawable.tile),
                    new Executor() {
                        @Override public void execute(Runnable job) { a.runOnUiThread(job); }
                    },
                    new Consumer<Integer>() {
                        // 0: the person said no. 1: it was there already. 2: added. 1000 and up: the phone could not ask.
                        @Override public void accept(Integer code) {
                            boolean yes = code == 1 || code == 2;
                            if (yes) added(a, true);
                            r.onResult(yes, code >= 1000);
                        }
                    });
        } catch (RuntimeException e) {
            r.onResult(false, true);
        }
    }

    @Override public void onTileAdded() { added(this, true); }

    @Override public void onTileRemoved() { added(this, false); }

    @Override public void onStartListening() {
        added(this, true);
        Tile t = getQsTile();
        if (t == null) return;
        t.setState(Tile.STATE_INACTIVE); // It opens something, so it never looks switched on.
        Tv tv = Tv.get(this);
        if (Build.VERSION.SDK_INT >= 29) t.setSubtitle(tv.host() == null ? null : tv.name());
        t.updateTile();
    }

    @SuppressWarnings("deprecation")
    @Override public void onClick() {
        Intent open = new Intent(this, MainActivity.class).setAction(Intent.ACTION_MAIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            // Android 14 stops apps that still pass a plain intent here.
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        } else {
            startActivityAndCollapse(open);
        }
    }
}
