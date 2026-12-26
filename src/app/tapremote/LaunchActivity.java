package app.tapremote;

import android.content.Intent;
import android.os.Bundle;

/** What a home-screen tap runs: opens one app on the TV. */
public final class LaunchActivity extends NoteActivity {
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Tv tv = Tv.get(this);
        String id = getIntent().getData() == null ? "" : getIntent().getData().getSchemeSpecificPart();
        final Apps.App app = tv.apps.find(id);
        if (tv.host() == null || app == null) {
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
            return;
        }
        show("Opening " + app.name + " on " + tv.name());
        tv.open(id, new Tv.Done() {
            @Override public void onDone(String error) { end(error == null ? app.name + " is open" : error, error == null); }
        });
    }
}
