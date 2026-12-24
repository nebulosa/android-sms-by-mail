package io.nebulosa.smsbymail.core;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

/** An SMTP server on localhost, with a certificate of the test's choice. */
final class FakeSmtp implements AutoCloseable {
    static final char[] PASS = "changeit".toCharArray();

    final List<String> commands = Collections.synchronizedList(new ArrayList<String>());
    final List<String> messages = Collections.synchronizedList(new ArrayList<String>());
    /** Reply by command word ("RCPT", "DATA", "." for the end of the data, "GREETING"). */
    final Map<String, String> replies = new HashMap<>();
    /** The server hangs up when it gets this command. */
    String hangUpOn;
    /** Sent in the clear glued to the STARTTLS reply, as an attacker on the wire would. */
    String injected = "";
    boolean offerStartTls = true;

    private final boolean implicitTls;
    private final SSLSocketFactory tls;
    private final ServerSocket server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
    private final Thread thread = new Thread(this::serve, "fake-smtp");

    FakeSmtp(boolean implicitTls, String certificate) throws Exception {
        this.implicitTls = implicitTls;
        tls = serverSide(certificate);
    }

    static SSLSocketFactory serverSide(String certificate) throws Exception {
        KeyManagerFactory kmf =
                KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(store(certificate), PASS);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(kmf.getKeyManagers(), null, null);
        return context.getSocketFactory();
    }

    static KeyStore store(String name) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(new File(AllTests.certs, name + ".p12"))) {
            ks.load(in, PASS);
        }
        return ks;
    }

    /** What a phone has: a list of trusted authorities, here with the test one alone. */
    static SSLSocketFactory trustingTestCa() throws Exception {
        TrustManagerFactory tmf =
                TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(store("trust"));
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, tmf.getTrustManagers(), null);
        return context.getSocketFactory();
    }

    FakeSmtp start() {
        thread.setDaemon(true);
        thread.start();
        return this;
    }

    int port() {
        return server.getLocalPort();
    }

    @Override
    public void close() throws Exception {
        server.close();
        thread.join(5000);
    }

    private void serve() {
        while (!server.isClosed()) {
            try (Socket s = server.accept()) {
                s.setSoTimeout(20_000);
                talk(implicitTls ? secure(s) : s);
            } catch (IOException e) {
                // A client that refuses the certificate or hangs up ends here: the test judges
                // what the client reported and what was recorded.
                commands.add("(connection ended: " + e.getClass().getSimpleName() + ")");
            }
        }
    }

    private Socket secure(Socket plain) throws IOException {
        SSLSocket s = (SSLSocket) tls.createSocket(plain, "localhost", plain.getPort(), true);
        s.setUseClientMode(false);
        s.startHandshake();
        return s;
    }

    private void talk(Socket s) throws IOException {
        BufferedReader in = reader(s);
        OutputStream out = s.getOutputStream();
        boolean secure = implicitTls;
        reply(out, "GREETING", "220 fake ESMTP");
        while (true) {
            String line = in.readLine();
            if (line == null) {
                return;
            }
            commands.add(line);
            String word = line.split("[ :]")[0];
            if (word.equals(hangUpOn)) {
                return;
            }
            switch (word) {
                case "EHLO":
                    reply(out, word, "250-fake\r\n"
                            + (!secure && offerStartTls ? "250-STARTTLS\r\n" : "")
                            + (secure ? "250-AUTH LOGIN PLAIN\r\n" : "") + "250 SIZE 1000000");
                    break;
                case "STARTTLS":
                    out.write(("220 go ahead\r\n" + injected).getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    s = secure(s);
                    in = reader(s);
                    out = s.getOutputStream();
                    secure = true;
                    break;
                case "AUTH":
                    reply(out, word, "235 ok");
                    break;
                case "DATA":
                    if (replies.containsKey("DATA")) {
                        reply(out, word, "");
                        break;
                    }
                    reply(out, "", "354 go");
                    StringBuilder m = new StringBuilder();
                    for (String l = in.readLine(); !l.equals("."); l = in.readLine()) {
                        m.append(l.startsWith(".") ? l.substring(1) : l).append("\r\n");
                    }
                    messages.add(m.toString());
                    if (".".equals(hangUpOn)) {
                        return;
                    }
                    reply(out, ".", "250 queued");
                    break;
                case "QUIT":
                    reply(out, word, "221 bye");
                    return;
                default:
                    reply(out, word, "250 ok");
            }
        }
    }

    private void reply(OutputStream out, String word, String normal) throws IOException {
        String text = replies.getOrDefault(word, normal) + "\r\n";
        out.write(text.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private static BufferedReader reader(Socket s) throws IOException {
        return new BufferedReader(
                new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
    }
}
