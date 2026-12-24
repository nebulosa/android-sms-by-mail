package io.nebulosa.smsbymail.core;

/** One mail to one address. */
public final class Mail {
    public final String from;
    public final String to;
    public final String subject;
    public final String body;
    /** The same on every retry, so a receiver can tell a repeated mail. */
    public final String id;
    public final long date;

    public Mail(String from, String to, String subject, String body, String id, long date) {
        this.from = from;
        this.to = to;
        this.subject = subject;
        this.body = body;
        this.id = id;
        this.date = date;
    }
}
