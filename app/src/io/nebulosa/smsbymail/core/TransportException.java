package io.nebulosa.smsbymail.core;

/** Why a mail did not go. The message is shown on the screen and never holds a secret. */
public final class TransportException extends Exception {
    private static final long serialVersionUID = 1;

    public enum Kind {
        /** No network, no trust: nothing can be sent now. */
        SESSION,
        /** The same, and only a person can solve it: the user or the password is wrong. */
        LOGIN,
        /** The server refused this mail; the session goes on with the next. */
        MAIL
    }

    public final Kind kind;

    public TransportException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }
}
