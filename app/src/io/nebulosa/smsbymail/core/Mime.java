package io.nebulosa.smsbymail.core;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.TimeZone;

/** Turns a mail into the text SMTP carries: short ASCII lines, no line starting with a dot. */
final class Mime {
    /** Bytes per encoded word: 56 base64 characters, 77 with its frame and "Subject: ". */
    private static final int WORD_BYTES = 42;

    private Mime() {}

    static String render(Mail m) {
        String domain = m.from.substring(m.from.indexOf('@') + 1);
        String text = m.body.replace("\r\n", "\n").replace("\n", "\r\n");
        String encoded = Base64.getMimeEncoder(76, new byte[] {'\r', '\n'})
                .encodeToString(text.getBytes(StandardCharsets.UTF_8));
        return "From: " + m.from + "\r\n"
                + "To: " + m.to + "\r\n"
                + "Subject: " + header(m.subject) + "\r\n"
                + "Date: " + Format.date("EEE, d MMM yyyy HH:mm:ss Z", m.date,
                        TimeZone.getTimeZone("UTC")) + "\r\n"
                + "Message-ID: <" + m.id + "@" + domain + ">\r\n"
                + "MIME-Version: 1.0\r\n"
                + "Content-Type: text/plain; charset=UTF-8\r\n"
                + "Content-Transfer-Encoding: base64\r\n"
                + "\r\n"
                + encoded + "\r\n";
    }

    /** Short ASCII goes as it is; anything else as RFC 2047 encoded words, one per line. */
    private static String header(String text) {
        String clean = text.replaceAll("[\r\n]+", " ");
        if (clean.matches("[\\x20-\\x7e]{0,68}")) {
            return clean;
        }
        StringBuilder out = new StringBuilder();
        StringBuilder word = new StringBuilder();
        int bytes = 0;
        for (int i = 0; i < clean.length();) {
            int cp = clean.codePointAt(i);
            String ch = new String(Character.toChars(cp));
            int size = ch.getBytes(StandardCharsets.UTF_8).length;
            if (bytes + size > WORD_BYTES) {
                out.append(encodedWord(word.toString())).append("\r\n ");
                word.setLength(0);
                bytes = 0;
            }
            word.append(ch);
            bytes += size;
            i += Character.charCount(cp);
        }
        return out.append(encodedWord(word.toString())).toString();
    }

    private static String encodedWord(String text) {
        return "=?UTF-8?B?" + Base64.getEncoder().encodeToString(
                text.getBytes(StandardCharsets.UTF_8)) + "?=";
    }
}
