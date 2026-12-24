package io.nebulosa.smsbymail.core;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** The SMTP client against a real server on localhost, over real TLS. */
public final class SmtpTest {
    private static final String PASSWORD = "s3cret-word";

    private static SmtpTransport client(FakeSmtp server, String security) throws Exception {
        // A handshake takes seconds on a busy machine; only silence is given little time, below.
        return client(server.port(), security, "localhost", 20_000);
    }

    private static SmtpTransport client(int port, String security, String host,
            int timeoutMs) throws Exception {
        Config c = Config.parse("smtp.host=" + host + "\nsmtp.port=" + port + "\nsmtp.security="
                + security + "\nsmtp.user=user\nsmtp.password=" + PASSWORD
                + "\nfrom=courier@example.com\n");
        return new SmtpTransport(c, FakeSmtp.trustingTestCa(), timeoutMs, ResTexts.english());
    }

    private static void sendOne(SmtpTransport client) throws Exception {
        try (Transport.Session s = client.open()) {
            s.send(MimeTest.mail("Hello", "\u00f1and\u00fa\n.\nend"));
        }
    }

    private static void delivers(boolean implicit, String security) throws Exception {
        try (FakeSmtp server = new FakeSmtp(implicit, "good").start()) {
            sendOne(client(server, security));
            Check.same(1, server.messages.size());
            Check.same("\u00f1and\u00fa\r\n.\r\nend", MimeTest.bodyOf(server.messages.get(0)));
            String auth = Base64.getEncoder().encodeToString(
                    ("\0user\0" + PASSWORD).getBytes(StandardCharsets.UTF_8));
            Check.that(server.commands.contains("AUTH PLAIN " + auth), "" + server.commands);
            Check.that(server.commands.contains("MAIL FROM:<courier@example.com>"),
                    "" + server.commands);
            Check.that(server.commands.contains("RCPT TO:<a@example.com>"),
                    "" + server.commands);
        }
    }

    public void testDeliversOverTls() throws Exception {
        delivers(true, "tls");
    }

    public void testDeliversOverStartTls() throws Exception {
        delivers(false, "starttls");
    }

    public void testNoSecretBeforeStartTls() throws Exception {
        try (FakeSmtp server = new FakeSmtp(false, "good").start()) {
            sendOne(client(server, "starttls"));
            int tls = server.commands.indexOf("STARTTLS");
            for (int i = 0; i < tls; i++) {
                Check.that(server.commands.get(i).startsWith("EHLO"), server.commands.get(i));
            }
        }
    }

    private static void refusesCertificate(String certificate, boolean implicit)
            throws Exception {
        try (FakeSmtp server = new FakeSmtp(implicit, certificate).start()) {
            TransportException e = Check.fails(TransportException.class,
                    () -> sendOne(client(server, implicit ? "tls" : "starttls")));
            Check.same(TransportException.Kind.SESSION, e.kind);
            Check.has(e.getMessage(), "certificate");
            Check.same(0, server.messages.size());
            for (String c : server.commands) {
                Check.that(!c.startsWith("AUTH") && !c.startsWith("MAIL"), c);
            }
        }
    }

    public void testRefusesUnknownAuthority() throws Exception {
        refusesCertificate("selfsigned", true);
        refusesCertificate("selfsigned", false);
    }

    public void testRefusesCertificateOfAnotherHost() throws Exception {
        refusesCertificate("otherhost", true);
        refusesCertificate("otherhost", false);
    }

    public void testRefusesExpiredCertificate() throws Exception {
        refusesCertificate("expired", true);
        refusesCertificate("expired", false);
    }

    public void testRefusesAServerWithoutStartTls() throws Exception {
        try (FakeSmtp server = new FakeSmtp(false, "good")) {
            server.offerStartTls = false;
            server.start();
            TransportException e = Check.fails(TransportException.class,
                    () -> sendOne(client(server, "starttls")));
            Check.same(TransportException.Kind.SESSION, e.kind);
            Check.that(!String.join(" ", server.commands).contains("AUTH"),
                    "" + server.commands);
        }
    }

    public void testRefusesTextInjectedBeforeTls() throws Exception {
        try (FakeSmtp server = new FakeSmtp(false, "good")) {
            server.injected = "250 AUTH PLAIN\r\n";
            server.start();
            Check.fails(TransportException.class, () -> sendOne(client(server, "starttls")));
            Check.same(0, server.messages.size());
        }
    }

    public void testWrongPasswordStopsTheSessionAndIsNotRepeated() throws Exception {
        try (FakeSmtp server = new FakeSmtp(true, "good")) {
            server.replies.put("AUTH", "535 bad credentials");
            server.start();
            TransportException e = Check.fails(TransportException.class,
                    () -> sendOne(client(server, "tls")));
            Check.same(TransportException.Kind.LOGIN, e.kind);
            Check.has(e.getMessage(), "535");
            Check.hasNot(e.getMessage(), PASSWORD);
        }
    }

    public void testAServerThatCannotSignInNowIsNotAWrongPassword() throws Exception {
        try (FakeSmtp server = new FakeSmtp(true, "good")) {
            server.replies.put("AUTH", "454 later");
            server.start();
            Check.same(TransportException.Kind.SESSION, Check.fails(TransportException.class,
                    () -> client(server, "tls").check()).kind);
        }
    }

    public void testACheckSignsInAndSendsNothing() throws Exception {
        try (FakeSmtp server = new FakeSmtp(false, "good").start()) {
            client(server, "starttls").check();
            String all = String.join("|", server.commands);
            Check.has(all, "|AUTH PLAIN ");
            Check.has(all, "|MAIL FROM:<courier@example.com>|RSET|QUIT");
            Check.hasNot(all, "RCPT");
            Check.same(0, server.messages.size());
        }
    }

    public void testACheckSaysWhatIsWrong() throws Exception {
        try (FakeSmtp server = new FakeSmtp(true, "good")) {
            server.replies.put("MAIL", "553 not yours");
            server.start();
            Check.has(Check.fails(TransportException.class,
                    () -> client(server, "tls").check()).getMessage(), "sender");
            server.replies.put("AUTH", "535 no");
            Check.has(Check.fails(TransportException.class,
                    () -> client(server, "tls").check()).getMessage(), "password");
        }
        try (FakeSmtp plain = new FakeSmtp(false, "good").start()) {
            // The commonest mistake: TLS on the port of STARTTLS.
            String said = Check.fails(TransportException.class,
                    () -> client(plain, "tls").check()).getMessage();
            Check.has(said, "port");
            Check.hasNot(said, "Exception");
        }
    }

    public void testRefusedAddressLeavesTheSessionUsable() throws Exception {
        try (FakeSmtp server = new FakeSmtp(true, "good")) {
            server.replies.put("RCPT", "550-no such\r\n550 user");
            server.start();
            try (Transport.Session s = client(server, "tls").open()) {
                TransportException e = Check.fails(TransportException.class,
                        () -> s.send(MimeTest.mail("x", "y")));
                Check.same(TransportException.Kind.MAIL, e.kind);
                Check.has(e.getMessage(), "550");
                server.replies.remove("RCPT");
                s.send(MimeTest.mail("x", "z"));
            }
            Check.same(1, server.messages.size());
            Check.that(server.commands.contains("RSET"), "" + server.commands);
        }
    }

    public void testRefusedContentIsTheMailsProblem() throws Exception {
        for (String step : new String[] {"MAIL", "DATA", "."}) {
            try (FakeSmtp server = new FakeSmtp(true, "good")) {
                server.replies.put(step, "554 rejected");
                server.start();
                TransportException e = Check.fails(TransportException.class,
                        () -> sendOne(client(server, "tls")));
                Check.same(TransportException.Kind.MAIL, e.kind);
            }
        }
    }

    public void testServerClosingIsTheSessionsProblem() throws Exception {
        try (FakeSmtp server = new FakeSmtp(true, "good")) {
            server.replies.put("MAIL", "421 too busy");
            server.start();
            TransportException e = Check.fails(TransportException.class,
                    () -> sendOne(client(server, "tls")));
            Check.same(TransportException.Kind.SESSION, e.kind);
        }
        for (String step : new String[] {"EHLO", "AUTH", "RCPT", "."}) {
            try (FakeSmtp server = new FakeSmtp(true, "good")) {
                server.hangUpOn = step;
                server.start();
                TransportException e = Check.fails(TransportException.class,
                        () -> sendOne(client(server, "tls")));
                Check.same(TransportException.Kind.SESSION, e.kind);
            }
        }
    }

    public void testNobodyListeningAndNobodyAnswering() throws Exception {
        int free;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            free = s.getLocalPort();
        }
        Check.same(TransportException.Kind.SESSION, Check.fails(TransportException.class,
                () -> sendOne(client(free, "tls", "localhost", 3000))).kind);
        try (ServerSocket mute = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            long start = System.nanoTime();
            Check.same(TransportException.Kind.SESSION, Check.fails(TransportException.class,
                    () -> sendOne(client(mute.getLocalPort(), "starttls", "localhost", 3000))).kind);
            Check.that(System.nanoTime() - start < 10_000_000_000L, "it must time out");
        }
        Check.same(TransportException.Kind.SESSION, Check.fails(TransportException.class,
                () -> sendOne(client(465, "tls", "no-such-host.invalid", 3000))).kind);
    }

    public void testBackToBackMailsInOneSession() throws Exception {
        try (FakeSmtp server = new FakeSmtp(true, "good").start()) {
            try (Transport.Session s = client(server, "tls").open()) {
                s.send(MimeTest.mail("1", "one"));
                s.send(MimeTest.mail("2", "two"));
            }
            Check.same(2, server.messages.size());
            Check.same(1, java.util.Collections.frequency(server.commands, "QUIT"));
        }
    }
}
