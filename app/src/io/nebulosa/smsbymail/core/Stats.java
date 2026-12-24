package io.nebulosa.smsbymail.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Properties;

/** The counters and the little state between passes, on disk. No text of a message ever. */
public final class Stats {
    public static final String RECEIVED = "received";
    public static final String SENT = "sent";
    public static final String SENT_AT = "sentAt";
    public static final String NOT_FORWARDED = "notForwarded";
    public static final String NOT_FORWARDED_AT = "notForwardedAt";
    public static final String ERROR_AT = "errorAt";
    public static final String FAILED_SESSIONS = "failedSessions";
    /** 1 while the mail account waits for a person to give the permission to send again. */
    public static final String LOGIN_REFUSED = "loginRefused";
    /** How far the first run got, see {@link Setup}. */
    public static final String SETUP = "setup";
    public static final String CONSENT_AT = "consentAt";
    private static final String NOT_YET = "notYet";
    /** Whether the person lets the app look in the inbox: 0 not asked yet, else YES or NO. */
    public static final String INBOX = "inbox";
    public static final long YES = 1;
    public static final long NO = 2;
    /** YES to send also before the first unlock after a restart. */
    public static final String EARLY = "early";
    /** Up to where the inbox is settled, see {@link Missed}. */
    static final String INBOX_ROW = "inboxRow";
    /** Since when, if the person had said no before. */
    static final String INBOX_SINCE = "inboxSince";
    static final String INBOX_DATE = "inboxDate";
    /** The same for the RCS chats, and since when they are forwarded, see {@link Chats}. */
    static final String CHAT_ROW = "chatRow";
    static final String CHAT_DATE = "chatDate";
    static final String CHAT_SINCE = "chatSince";
    /** SMS that were found late and sent, and ones too old to send. */
    public static final String LATE = "late";
    public static final String LEFT_OUT = "leftOut";
    public static final String LEFT_OUT_AT = "leftOutAt";
    /** What the notification says now, 0 for nothing, see Trouble. */
    public static final String TOLD = "told";
    /** 1 once the person was asked about notifications. */
    public static final String NOTICES = "notices";
    public static final String BAD_GOODBYES = "badGoodbyes";
    private static final String LAST_FROM = "lastFrom.";
    private static final String FAILED_AT = "failedAt";
    private static final long ONE_FAILURE_MS = 20 * 1000L;
    private static final String ERROR = "error";
    private static final String NOT_FORWARDED_SIM = "notForwardedSim";

    private final File file;
    private final Properties values = new Properties();

    /** @param file null to keep them in memory only */
    public Stats(File file, Texts texts) throws IOException {
        this.file = file;
        if (file == null || !file.exists()) {
            return;
        }
        try {
            values.load(new ByteArrayInputStream(Files.readAllBytes(file.toPath())));
            for (String key : values.stringPropertyNames()) {
                if (!key.equals(ERROR) && !key.equals(NOT_FORWARDED_SIM)) {
                    get(key);
                }
            }
        } catch (IllegalArgumentException e) {
            values.clear();
            error(texts.get(Msg.err_counters), System.currentTimeMillis());
        }
    }

    /** Everything in one text, to notice a change. */
    public synchronized String text() {
        return values.toString();
    }

    public synchronized long get(String key) {
        return Long.parseLong(values.getProperty(key, "0"));
    }

    private void put(String key, long value) {
        values.setProperty(key, Long.toString(value));
    }

    public synchronized void set(String key, long value) throws IOException {
        put(key, value);
        save();
    }

    private void save() throws IOException {
        if (file == null) {
            return;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        values.store(out, null);
        Disk.write(file, out.toByteArray());
    }

    public synchronized void received(int subId, long now) throws IOException {
        put(RECEIVED, get(RECEIVED) + 1);
        put(LAST_FROM + subId, now);
        save();
    }

    public synchronized void sent(long now) throws IOException {
        put(SENT, get(SENT) + 1);
        put(SENT_AT, now);
        save();
    }

    public synchronized void notForwarded(int subId, String sim, long now) throws IOException {
        put(NOT_FORWARDED, get(NOT_FORWARDED) + 1);
        put(NOT_FORWARDED_AT, now);
        put(LAST_FROM + subId, now);
        values.setProperty(NOT_FORWARDED_SIM, sim);
        save();
    }

    public String lastNotForwarded() {
        return values.getProperty(NOT_FORWARDED_SIM, "");
    }

    /** When the last message came through that SIM: how a person tells which SIM is which. */
    public long lastFrom(int subId) {
        return get(LAST_FROM + subId);
    }

    public synchronized void error(String what, long now) throws IOException {
        values.setProperty(ERROR, what);
        put(ERROR_AT, now);
        save();
    }

    public String lastError() {
        return values.getProperty(ERROR, "");
    }

    /** The person read what the app does with the messages and agreed. */
    public synchronized void consented(long now) throws IOException {
        put(CONSENT_AT, now);
        put(NOT_YET, 0);
        save();
    }

    /**
     * It is being set up from a computer: a SIM may be on, and nothing of it goes out until the end.
     * Without a consent alone it would go out: if the counters are lost, a phone that forwards must
     * not fall silent.
     */
    public synchronized void waitForConsent() throws IOException {
        if (get(CONSENT_AT) == 0) {
            put(NOT_YET, 1);
            save();
        }
    }

    public boolean waitsForConsent() {
        return get(NOT_YET) != 0;
    }

    /**
     * After a no, a yes counts from then on; the first yes also covers what was missed before the
     * person was asked.
     */
    public synchronized void lookInInbox(boolean yes, long now) throws IOException {
        if (yes && get(INBOX) == NO) {
            put(INBOX_SINCE, now);
        }
        put(INBOX, yes ? YES : NO);
        save();
    }

    /**
     * Several things may start a pass in the same seconds: together they count as one failure, or
     * a moment without the server would make the next try wait for minutes.
     */
    synchronized void sessionFailed(boolean loginRefused, long now) throws IOException {
        if (get(FAILED_SESSIONS) == 0 || Math.abs(now - get(FAILED_AT)) >= ONE_FAILURE_MS) {
            put(FAILED_SESSIONS, get(FAILED_SESSIONS) + 1);
            put(FAILED_AT, now);
        }
        put(LOGIN_REFUSED, loginRefused ? 1 : 0);
        save();
    }

    public synchronized void sessionWorked() throws IOException {
        if (get(FAILED_SESSIONS) != 0) {
            put(FAILED_SESSIONS, 0);
            put(LOGIN_REFUSED, 0);
            save();
        }
    }

    synchronized void badGoodbye() throws IOException {
        put(BAD_GOODBYES, get(BAD_GOODBYES) + 1);
        save();
    }
}
