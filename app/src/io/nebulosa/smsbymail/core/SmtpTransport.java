package io.nebulosa.smsbymail.core;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * SMTP over TLS, from the first byte or after STARTTLS. The certificate is checked against the
 * authorities of the given factory and against the server's name; there is no way to skip either,
 * and the password travels only once both passed.
 */
public final class SmtpTransport implements Transport {
    private static final int MAX_LINE = 2000;
    private static final int MAX_LINES = 100;

    private final Config config;
    private final SSLSocketFactory tls;
    private final int timeoutMs;
    private final Texts texts;

    public SmtpTransport(Config config, SSLSocketFactory tls, int timeoutMs, Texts texts) {
        this.config = config;
        this.tls = tls;
        this.timeoutMs = timeoutMs;
        this.texts = texts;
    }

    @Override
    public Session open() throws TransportException {
        SmtpSession s = new SmtpSession();
        try {
            s.connect();
        } catch (IOException e) {
            TransportException why = describe(e);
            try {
                s.drop();
            } catch (IOException onClose) {
                why.addSuppressed(onClose);
            }
            throw why;
        }
        return s;
    }

    /**
     * Connects, signs in and asks whether the sender is fine, without sending anything.
     *
     * @throws IOException when only the goodbye failed: the settings are good
     */
    public void check() throws TransportException, IOException {
        try (SmtpSession s = (SmtpSession) open()) {
            s.sender();
        }
    }

    private TransportException describe(IOException e) {
        if (e instanceof LoginRefused) {
            return new TransportException(TransportException.Kind.LOGIN,
                    texts.get(Msg.net_login, e.getMessage()), e);
        }
        return e instanceof Refused
                ? new TransportException(TransportException.Kind.SESSION,
                        texts.get(Msg.net_refused, e.getMessage()), e)
                : NetFault.describe(e, texts);
    }

    /** A reply other than the expected one. */
    private static class Refused extends IOException {
        private static final long serialVersionUID = 1;
        final String code;

        Refused(String reply) {
            super(reply);
            code = reply.substring(0, 3);
        }
    }

    /** The server said no to the user or the password, for good. */
    private static final class LoginRefused extends Refused {
        private static final long serialVersionUID = 1;

        LoginRefused(String reply) {
            super(reply);
        }
    }

    private final class SmtpSession implements Session {
        private Socket socket = new Socket();
        private InputStream in;
        private OutputStream out;
        private boolean broken;

        void connect() throws IOException {
            socket.connect(new InetSocketAddress(config.host, config.port), timeoutMs);
            socket.setSoTimeout(timeoutMs);
            if (config.security == Config.Security.TLS) {
                secure();
            } else {
                streams();
            }
            expect("220");
            String offers = hello();
            if (config.security == Config.Security.STARTTLS) {
                if (!offers.contains("\nSTARTTLS\n")) {
                    throw new IOException(texts.get(Msg.net_no_starttls));
                }
                command("STARTTLS", "220");
                // Anything already here was sent in the clear by whoever is on the wire.
                if (in.available() > 0) {
                    throw new IOException(texts.get(Msg.net_clear_data));
                }
                secure();
                hello();
            }
            if (!config.user.isEmpty()) {
                login();
            }
        }

        private void login() throws IOException {
            try {
                command("AUTH PLAIN " + Base64.getEncoder().encodeToString(
                        ("\0" + config.user + "\0" + config.password)
                                .getBytes(StandardCharsets.UTF_8)), "235");
            } catch (Refused e) {
                // With 4 it is the server that cannot now.
                throw e.code.startsWith("5") ? new LoginRefused(e.getMessage()) : e;
            }
        }

        private void sender() throws TransportException {
            try {
                command("MAIL FROM:<" + config.from + ">", "250");
                command("RSET", "250");
            } catch (Refused e) {
                throw new TransportException(TransportException.Kind.MAIL,
                        texts.get(Msg.net_sender, e.getMessage()), e);
            } catch (IOException e) {
                broken = true;
                throw describe(e);
            }
        }

        private void secure() throws IOException {
            SSLSocket s = (SSLSocket) tls.createSocket(socket, config.host, config.port, true);
            socket = s;
            SSLParameters p = s.getSSLParameters();
            // "HTTPS" is the name of the rule "the certificate must be for this host".
            p.setEndpointIdentificationAlgorithm("HTTPS");
            s.setSSLParameters(p);
            s.startHandshake();
            streams();
        }

        private void streams() throws IOException {
            in = new BufferedInputStream(socket.getInputStream());
            out = socket.getOutputStream();
        }

        /** @return the server's offers, each between line feeds, in capitals */
        private String hello() throws IOException {
            return command("EHLO [127.0.0.1]", "250").toUpperCase(Locale.ROOT);
        }

        private String command(String line, String code) throws IOException {
            write(line + "\r\n");
            return expect(code);
        }

        private void write(String text) throws IOException {
            out.write(text.getBytes(StandardCharsets.US_ASCII));
            out.flush();
        }

        /** Reads one reply, of one or more lines, and returns their texts between line feeds. */
        private String expect(String code) throws IOException {
            StringBuilder all = new StringBuilder("\n");
            for (int i = 0; i < MAX_LINES; i++) {
                String line = line();
                if (!line.matches("[2-5][0-9]{2}([ -].*)?")) {
                    throw new IOException(texts.get(Msg.net_not_smtp));
                }
                all.append(line.length() > 4 ? line.substring(4) : "").append('\n');
                if (line.length() == 3 || line.charAt(3) == ' ') {
                    if (!line.startsWith(code)) {
                        throw new Refused(line.substring(0, 3)
                                + all.toString().replace('\n', ' '));
                    }
                    return all.toString();
                }
            }
            throw new IOException(texts.get(Msg.net_too_long));
        }

        private String line() throws IOException {
            ByteArrayOutputStream line = new ByteArrayOutputStream();
            for (int b = in.read(); b != '\n'; b = in.read()) {
                if (b < 0) {
                    throw new IOException(texts.get(Msg.net_closed));
                }
                if (line.size() > MAX_LINE) {
                    throw new IOException(texts.get(Msg.net_too_long));
                }
                line.write(b);
            }
            return new String(line.toByteArray(), StandardCharsets.UTF_8)
                    .replaceAll("\\p{Cntrl}", "");
        }

        @Override
        public void send(Mail mail) throws TransportException {
            try {
                command("MAIL FROM:<" + mail.from + ">", "250");
                command("RCPT TO:<" + mail.to + ">", "25");
                command("DATA", "354");
                write(Mime.render(mail) + ".\r\n");
                expect("250");
            } catch (Refused e) {
                // 421 is the server announcing that it hangs up.
                if (e.code.equals("421")) {
                    broken = true;
                    throw describe(e);
                }
                reset(e);
                throw new TransportException(TransportException.Kind.MAIL,
                        texts.get(Msg.net_mail_refused, e.getMessage()), e);
            } catch (IOException e) {
                broken = true;
                throw describe(e);
            }
        }

        /** Clears the refused mail, so the next one starts clean. */
        private void reset(Refused why) throws TransportException {
            try {
                command("RSET", "250");
            } catch (IOException e) {
                broken = true;
                e.addSuppressed(why);
                throw describe(e);
            }
        }

        @Override
        public void close() throws IOException {
            try {
                if (!broken) {
                    command("QUIT", "221");
                }
            } finally {
                drop();
            }
        }

        void drop() throws IOException {
            socket.close();
        }
    }
}
