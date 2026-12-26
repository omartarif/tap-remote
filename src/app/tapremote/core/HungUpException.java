package app.tapremote.core;

import java.io.IOException;

/** The connection closed right after a link was sent. A real Chromecast does this when nothing on it opens that link. */
public final class HungUpException extends IOException {
    public final String link;

    HungUpException(String link) {
        super("The TV closed the connection");
        this.link = link;
    }
}
