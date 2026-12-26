package app.tapremote;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import app.tapremote.core.TvHelper;
import java.io.ByteArrayOutputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The part that runs on the TV, when the app is installed there too. The remote reaches it with a link:
 * tapremotetv://open?app=PACKAGE opens an app, tapremotetv://apps?port=N&key=K hands the list of apps to the phone.
 */
public final class TvActivity extends Activity {
    private static final int ICON = 96;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Uri link = getIntent().getData();
        // On a phone this screen has no business, whoever calls it.
        if (link == null || !link.isHierarchical() || !getPackageManager().hasSystemFeature("android.software.leanback")) {
            finish();
        } else if ("open".equals(link.getHost())) {
            open(link.getQueryParameter("app"));
            finish();
        } else if ("apps".equals(link.getHost())) {
            sendApps(link.getQueryParameter("port"), link.getQueryParameter("key"));
        } else {
            finish();
        }
    }

    private void open(String pkg) {
        if (pkg == null) return;
        PackageManager pm = getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        try {
            if (i == null) throw new IllegalStateException();
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        } catch (RuntimeException e) {
            Toast.makeText(this, "This app is not on the TV any more", Toast.LENGTH_LONG).show();
        }
    }

    private void sendApps(final String port, final String key) {
        TextView note = new TextView(this);
        float dp = getResources().getDisplayMetrics().density;
        note.setText("Sending the list of apps to your phone");
        note.setTextColor(0xFFF1F4F9);
        note.setTextSize(18);
        note.setPadding((int) (24 * dp), (int) (14 * dp), (int) (24 * dp), (int) (14 * dp));
        GradientDrawable back = new GradientDrawable();
        back.setColor(0xFF222B3C);
        back.setCornerRadius(18 * dp);
        note.setBackground(back);
        FrameLayout root = new FrameLayout(this);
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        at.bottomMargin = (int) (48 * dp);
        root.addView(note, at);
        setContentView(root);
        new Thread("send-apps") {
            @Override public void run() {
                TvHelper.serveOnce(port, key, new TvHelper.Source() {
                    @Override public String text() { return list(); }
                });
                runOnUiThread(new Runnable() {
                    @Override public void run() { finish(); }
                });
            }
        }.start();
    }

    /** Every app that can be opened: the ones made for TVs first, then the rest. */
    private String list() {
        JSONArray out = new JSONArray();
        Set<String> done = new HashSet<String>();
        done.add(getPackageName());
        for (String kind : new String[] {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            PackageManager pm = getPackageManager();
            List<ResolveInfo> found = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(kind), 0);
            for (ResolveInfo r : found) {
                ApplicationInfo a = r.activityInfo.applicationInfo;
                if (!done.add(a.packageName)) continue;
                try {
                    out.put(new JSONObject().put("package", a.packageName).put("name", String.valueOf(a.loadLabel(pm))).put("icon", icon(a.loadIcon(pm))));
                } catch (JSONException e) {
                    // Leave this one out.
                } catch (RuntimeException e) {
                    // An app with broken resources. Leave it out.
                }
            }
        }
        return out.toString();
    }

    private static String icon(Drawable d) {
        Bitmap b = Bitmap.createBitmap(ICON, ICON, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, ICON, ICON);
        d.draw(new Canvas(b));
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, o);
        return Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
    }
}
