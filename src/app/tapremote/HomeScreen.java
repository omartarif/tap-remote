package app.tapremote;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.net.Uri;
import android.view.View;
import android.widget.RemoteViews;
import java.util.ArrayList;
import java.util.List;

/** Everything that lives on the phone's home screen: the widget, single icons and the long-press menu. */
public final class HomeScreen extends AppWidgetProvider {
    private static final int[] SLOTS = {R.id.k0, R.id.k1, R.id.k2, R.id.k3};

    static Intent launch(Context c, Apps.App a) {
        return new Intent(c, LaunchActivity.class).setAction("app.tapremote.OPEN").setData(Uri.fromParts("tapremote", a.id, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
    }

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) { draw(c, m, ids); }

    private static void draw(Context c, AppWidgetManager m, int[] ids) {
        if (ids.length == 0) return;
        List<Apps.App> apps = Tv.get(c).apps.chosen();
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        for (int i = 0; i < SLOTS.length; i++) {
            if (i >= apps.size()) {
                v.setViewVisibility(SLOTS[i], View.GONE);
                continue;
            }
            Apps.App a = apps.get(i);
            v.setViewVisibility(SLOTS[i], View.VISIBLE);
            v.setImageViewBitmap(SLOTS[i], KeyArt.key(a, 300, 200));
            v.setContentDescription(SLOTS[i], "Open " + a.name + " on the TV");
            v.setOnClickPendingIntent(SLOTS[i], PendingIntent.getActivity(c, 0, launch(c, a),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }
        m.updateAppWidget(ids, v);
    }

    /** Call after the list of apps changes. */
    static void refresh(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (m != null) draw(c, m, m.getAppWidgetIds(new ComponentName(c, HomeScreen.class)));
        ShortcutManager s = c.getSystemService(ShortcutManager.class);
        if (s == null) return;
        List<ShortcutInfo> l = new ArrayList<ShortcutInfo>();
        for (Apps.App a : Tv.get(c).apps.chosen()) {
            if (l.size() < Math.min(4, s.getMaxShortcutCountPerActivity())) l.add(shortcut(c, a, l.size()));
        }
        try {
            s.setDynamicShortcuts(l);
            // Icons already on the home screen follow the name and color of their button.
            List<ShortcutInfo> all = new ArrayList<ShortcutInfo>();
            for (Apps.App a : Tv.get(c).apps.chosen()) all.add(shortcut(c, a, 0));
            s.updateShortcuts(all);
        } catch (RuntimeException tooOftenOrLocked) {
            // The menu keeps its previous entries.
        }
    }

    private static ShortcutInfo shortcut(Context c, Apps.App a, int rank) {
        return new ShortcutInfo.Builder(c, a.id).setShortLabel(a.name).setLongLabel(a.name + " on TV")
                .setIcon(KeyArt.icon(a)).setIntent(launch(c, a)).setRank(rank).build();
    }

    /** Asks the phone to put one app's icon on the home screen. Returns false if the phone cannot do that. */
    static boolean pin(Context c, Apps.App a) {
        ShortcutManager s = c.getSystemService(ShortcutManager.class);
        try {
            return s != null && s.isRequestPinShortcutSupported() && s.requestPinShortcut(shortcut(c, a, 0), null);
        } catch (RuntimeException e) {
            return false;
        }
    }
}
