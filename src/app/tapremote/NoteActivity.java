package app.tapremote;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

/** A see-through screen with a small message at the bottom, over whatever the person was looking at. A tap closes it. */
abstract class NoteActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView note;

    /** Shows the message, and replaces the one that was there. */
    final void show(String text) {
        if (note == null) build();
        note.setText(text);
    }

    /** The last message: a moment for good news, longer for something to read. */
    final void end(String text, boolean good) {
        show(text);
        main.postDelayed(new Runnable() {
            @Override public void run() { finish(); }
        }, good ? 700 : 4500);
    }

    private void build() {
        float dp = getResources().getDisplayMetrics().density;
        note = new TextView(this);
        note.setTextColor(0xFFF1F4F9);
        note.setTextSize(16);
        note.setPadding((int) (22 * dp), (int) (14 * dp), (int) (22 * dp), (int) (14 * dp));
        GradientDrawable back = new GradientDrawable();
        back.setColor(0xFF222B3C);
        back.setCornerRadius(18 * dp);
        note.setBackground(back);
        note.setElevation(8 * dp);
        note.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        FrameLayout root = new FrameLayout(this);
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        int side = (int) (24 * dp);
        at.setMargins(side, side, side, (int) (72 * dp));
        root.addView(note, at);
        root.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        setContentView(root);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacksAndMessages(null);
    }
}
