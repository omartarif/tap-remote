package app.tapremote;

import android.content.Intent;
import android.os.Bundle;
import app.tapremote.core.YouTubeLink;

/**
 * Tap Remote in the phone's share menu. A YouTube link plays on the TV without leaving the app it came from.
 * Anything else goes to the remote, which offers to add a button for it.
 */
public final class ShareActivity extends NoteActivity {
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        final Tv tv = Tv.get(this);
        String text = getIntent().getStringExtra(Intent.EXTRA_TEXT);
        String link = YouTubeLink.forTv(text);
        if (link == null || tv.host() == null) {
            Intent remote = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (link == null) {
                remote.setAction(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, text)
                        .putExtra(Intent.EXTRA_SUBJECT, getIntent().getStringExtra(Intent.EXTRA_SUBJECT));
            }
            startActivity(remote);
            finish();
            return;
        }
        show("Sending to " + tv.name());
        tv.play(link, new Tv.Done() {
            @Override public void onDone(String error) { end(error == null ? "On " + tv.name() + " now" : error, error == null); }
        });
    }
}
