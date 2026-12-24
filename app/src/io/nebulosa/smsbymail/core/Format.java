package io.nebulosa.smsbymail.core;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** The text of the mails, in the phone's language. */
public final class Format {
    private static final String TIME = "MM/dd a hh:mm";

    private Format() {}

    /** @param template with {sender} and {date}; "" for the one of the app */
    public static String subject(String template, String sender, long receivedAt, TimeZone zone,
            Texts texts) {
        return (template.isEmpty() ? texts.get(Msg.mail_subject) : template)
                .replace("{date}", date(TIME, receivedAt, zone))
                .replace("{sender}", sender);
    }

    public static String body(String sender, String text, Texts texts) {
        return texts.get(Msg.mail_body, sender, text);
    }

    /** So that an old code does not look like a new one. */
    static String late(long receivedAt, long now, TimeZone zone, Texts texts) {
        long minutes = Math.max(1, (now - receivedAt) / 60000);
        return texts.get(Msg.late_body, date(TIME, receivedAt, zone), date(TIME, now, zone),
                minutes < 60 ? minutes + " min" : minutes / 60 + " h " + minutes % 60 + " min");
    }

    public static String testSubject(long now, TimeZone zone, Texts texts) {
        return texts.get(Msg.test_subject, date(TIME, now, zone));
    }

    public static String sender(String address, Texts texts) {
        String s = address == null ? "" : address.replaceAll("\\p{Cntrl}+", " ").trim();
        return s.isEmpty() ? texts.get(Msg.unknown_sender) : s;
    }

    /** A reason, which is written to follow a colon, standing alone. */
    public static String sentence(String reason) {
        if (reason.isEmpty()) {
            return reason;
        }
        int first = reason.offsetByCodePoints(0, 1);
        return reason.substring(0, first).toUpperCase(Locale.ROOT) + reason.substring(first);
    }

    /** Enough of an address to recognise it, for a log that may be shown to others. */
    public static String mask(String address) {
        return address.isEmpty() ? "" : address.charAt(0) + "***"
                + address.substring(Math.max(1, address.indexOf('@')));
    }

    /** A long SMS arrives as several parts, in order; a part without text is null. */
    public static String join(List<String> parts) {
        StringBuilder all = new StringBuilder();
        for (String part : parts) {
            all.append(part == null ? "" : part);
        }
        return all.toString();
    }

    /**
     * The identity of a message: the bytes the network delivered (they hold sender, text and the
     * time of the message centre) and the SIM. The same delivery announced twice gives the same.
     */
    public static String id(int subId, List<byte[]> pdus) {
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every Java has SHA-256", e);
        }
        sha.update(ByteBuffer.allocate(4).putInt(subId).array());
        for (byte[] pdu : pdus) {
            sha.update(ByteBuffer.allocate(4).putInt(pdu.length).array());
            sha.update(pdu);
        }
        StringBuilder hex = new StringBuilder();
        byte[] digest = sha.digest();
        for (int i = 0; i < 20; i++) {
            hex.append(String.format(Locale.US, "%02x", digest[i]));
        }
        return hex.toString();
    }

    static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    public static String date(String pattern, long at, TimeZone zone) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.US);
        f.setTimeZone(zone);
        return f.format(new Date(at));
    }
}
