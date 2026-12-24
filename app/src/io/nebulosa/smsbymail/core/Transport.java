package io.nebulosa.smsbymail.core;

import java.io.IOException;

/** A way to hand mails over; {@link SmtpTransport} is the one there is. */
public interface Transport {
    /** Connects and signs in. */
    Session open() throws TransportException;

    interface Session extends AutoCloseable {
        /** Returns only when the other side took responsibility for the mail. */
        void send(Mail mail) throws TransportException;

        /** Says goodbye; a failure here changes nothing for the mails already sent. */
        @Override
        void close() throws IOException;
    }
}
