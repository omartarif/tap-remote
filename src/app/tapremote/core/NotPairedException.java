package app.tapremote.core;

import java.io.IOException;

/** The TV does not know this phone, or it is not the TV we paired with. */
public final class NotPairedException extends IOException {
    public NotPairedException(String m, Throwable cause) { super(m, cause); }
}
