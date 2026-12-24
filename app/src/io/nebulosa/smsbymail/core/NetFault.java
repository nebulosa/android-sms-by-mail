package io.nebulosa.smsbymail.core;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.security.cert.CertificateException;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLPeerUnverifiedException;

/** Says in words why a connection failed. */
final class NetFault {
    private NetFault() {}

    static TransportException describe(IOException e, Texts texts) {
        String what;
        if (badCertificate(e)) {
            what = texts.get(Msg.net_certificate, origin(e));
        } else if (e instanceof SSLException) {
            what = texts.get(Msg.net_tls, origin(e));
        } else if (e instanceof UnknownHostException) {
            what = texts.get(Msg.net_unknown_host);
        } else if (e instanceof SocketTimeoutException) {
            what = texts.get(Msg.net_timeout);
        } else {
            what = texts.get(Msg.net_connection, origin(e));
        }
        return new TransportException(TransportException.Kind.SESSION, what, e);
    }

    /** What the first of the exceptions says, without the names of the classes around it. */
    private static String origin(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null) {
            t = t.getCause();
        }
        return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
    }

    private static boolean badCertificate(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof CertificateException || t instanceof SSLPeerUnverifiedException) {
                return true;
            }
        }
        return false;
    }
}
