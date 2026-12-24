package io.nebulosa.smsbymail.core;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MimeTest {
    static Mail mail(String subject, String body) {
        return new Mail("courier@example.com", "a@example.com", subject, body, "abc-1", 0L);
    }

    static String bodyOf(String message) {
        int split = message.indexOf("\r\n\r\n");
        return new String(Base64.getMimeDecoder().decode(message.substring(split + 4)),
                StandardCharsets.UTF_8);
    }

    static String subjectOf(String message) {
        String h = message.substring(message.indexOf("Subject: ") + 9);
        h = h.substring(0, Pattern.compile("\r\n(?! )").matcher(h).results().findFirst()
                .get().start());
        StringBuilder out = new StringBuilder();
        Matcher m = Pattern.compile("=\\?UTF-8\\?B\\?([^?]*)\\?=").matcher(h);
        while (m.find()) {
            out.append(new String(Base64.getDecoder().decode(m.group(1)), StandardCharsets.UTF_8));
        }
        return out.length() == 0 ? h : out.toString();
    }

    public void testPlainHeaders() {
        String m = Mime.render(mail("Hello", "x"));
        Check.has(m, "From: courier@example.com\r\n");
        Check.has(m, "To: a@example.com\r\n");
        Check.has(m, "Subject: Hello\r\n");
        Check.has(m, "Message-ID: <abc-1@example.com>\r\n");
        Check.has(m, "Date: Thu, 1 Jan 1970 00:00:00 +0000\r\n");
        Check.has(m, "Content-Type: text/plain; charset=UTF-8\r\n");
    }

    public void testUnicodeSurvives() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            text.append("\u00f1\u00e1 \ud83d\ude00 .\n.\n");
        }
        Check.same(text.toString().replace("\n", "\r\n"),
                bodyOf(Mime.render(mail("s", text.toString()))));
        String subject = text.toString().replace("\n", " ").trim();
        Check.same(subject, subjectOf(Mime.render(mail(subject, "x"))));
    }

    public void testLinesAreShortAsciiAndEndInCrLf() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            text.append("\u00f1");
        }
        String m = Mime.render(mail(text.toString(), text.toString()));
        Check.that(m.endsWith("\r\n"), "ends in CRLF");
        for (String line : m.split("\r\n")) {
            Check.that(line.length() <= 78, "long line: " + line);
            Check.that(line.matches("[\\x20-\\x7e]*"), "not plain ASCII: " + line);
            Check.that(!line.startsWith("."), "a dot would need stuffing: " + line);
        }
    }

    public void testNoHeaderCanBeInjected() {
        String m = Mime.render(mail("x\r\nBcc: evil@example.net", "y"));
        Check.that(!m.contains("\r\nBcc:"), m);
    }
}
