package app.tapremote.core;

import java.io.IOException;

/**
 * Makes the text box on the TV hold exactly what is in the phone's.
 *
 * Only the end that changed is sent. The TV reports its text after every edit, and what it reports is the truth:
 * if it is not what was wanted, the rest of the tries go from there. One mirror belongs to one connection.
 */
public final class TextMirror {
    private static final int KEY_DEL = 67;

    // Not final so that the tests can shorten it.
    public static long echoMs = 900;

    private final RemoteClient tv;
    /** Set once a TV turns out not to replace text: from then on Backspace does the deleting. */
    private boolean backspace;
    /** A box that keeps changing what is typed, for example one that only takes digits. It gets one try per edit. */
    private long stubborn = -1;

    public TextMirror(RemoteClient tv) { this.tv = tv; }

    /** Not for the main thread. Does nothing if no text box is open on the TV. */
    public void set(final String want) throws IOException {
        for (int turn = 0; turn < 4; turn++) {
            RemoteClient.TextBox box = tv.textBox();
            if (box == null || holds(box, want)) return;
            // First only the changed end, then once the whole text.
            int keep = turn == 1 && !backspace ? 0 : common(box.text, want);
            final long before = box.version;
            if (box.text.length() > keep && backspace) {
                final String kept = box.text.substring(0, keep);
                for (int i = box.text.length(); i > keep; i--) tv.key(KEY_DEL, RemoteClient.SHORT);
                waitFor(kept);
                box = tv.textBox();
                if (box == null) return;
                if (!box.text.equals(kept)) {
                    if (box.version != before) continue;
                    tv.assume(kept); // This TV does not report its text.
                }
                if (want.length() > keep) tv.edit(keep, keep, want.substring(keep));
            } else {
                tv.edit(keep, box.text.length(), want.substring(keep));
            }
            waitFor(want);
            RemoteClient.TextBox now = tv.textBox();
            if (now == null || holds(now, want)) return;
            if (now.version == before) {
                tv.assume(want);
                return;
            }
            if (stubborn == now.id) return;
            if (turn >= 1) backspace = true;
        }
        RemoteClient.TextBox left = tv.textBox();
        if (left != null) {
            stubborn = left.id;
            backspace = false;
        }
    }

    private void waitFor(final String want) {
        tv.await(new RemoteClient.Check() {
            @Override public boolean ok() {
                RemoteClient.TextBox b = tv.textBox();
                return b == null || holds(b, want);
            }
        }, echoMs);
    }

    /** Password boxes may report dots in place of the letters. */
    private static boolean holds(RemoteClient.TextBox box, String want) {
        if (box.text.equals(want)) return true;
        return box.secret && box.text.length() == want.length() && box.text.matches("[\u2022*]+");
    }

    /** How many characters both start with, without cutting an emoji in two. */
    static int common(String a, String b) {
        int n = 0, max = Math.min(a.length(), b.length());
        while (n < max && a.charAt(n) == b.charAt(n)) n++;
        if (n > 0 && Character.isHighSurrogate(a.charAt(n - 1))) n--;
        return n;
    }
}
