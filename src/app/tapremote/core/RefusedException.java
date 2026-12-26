package app.tapremote.core;

import java.io.IOException;

/** The TV was reached but hung up before saying anything. */
final class RefusedException extends IOException {
    RefusedException(Throwable cause) { super("The TV hung up", cause); }
}
