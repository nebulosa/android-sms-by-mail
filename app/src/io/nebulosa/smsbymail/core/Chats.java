package io.nebulosa.smsbymail.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The RCS messages the messaging app writes in the phone's message store. Android announces none of
 * them, so they are found there: each one once, and only what came since the app first looked.
 *
 * A row is written in steps, its sender and its text after it. One that is not whole yet is waited
 * for; what comes after it does not wait.
 */
public final class Chats {
    /** After this without a text it goes out as it is. */
    static final long GIVE_UP_MS = 10 * 60 * 1000L;
    /** Android does not tell of a text that comes after its row: so long it is looked for. */
    static final long LOOK_MS = 30 * 1000L;

    /** One message; the sender and what follows are read only if the row is open. */
    public static final class Row {
        public final long row;
        public final int subId;
        /** What the network calls it: the same if it is written down again. */
        final String name;
        /** When it came, in whole seconds. */
        public final long date;
        public String sender = "";
        public String text = "";
        /** Something of its content is there. */
        public boolean parts;
        /** And it is not only text. */
        public boolean attached;

        public Row(long row, int subId, String name, long date) {
            this.row = row;
            this.subId = subId;
            this.name = name;
            this.date = date;
        }
    }

    /** When this process first saw each one that is not whole. */
    private final Map<String, Long> seen = new HashMap<>();
    /** Some are being written right now: look again when {@link Missed#FRESH_MS} went by. */
    public boolean fresh;
    private long settledRow;
    private long settledDate;

    /** The first look sends nothing: it only says from where on. */
    public static void start(Stats stats, long lastRow, long now) throws IOException {
        if (stats.get(Stats.CHAT_SINCE) == 0) {
            stats.set(Stats.CHAT_ROW, lastRow);
            stats.set(Stats.CHAT_DATE, now);
            stats.set(Stats.CHAT_SINCE, now);
        }
    }

    /** Whether it still has to be looked at. */
    public static boolean isOpen(Stats stats, Row r) {
        long since = Arrivals.since(stats, r.subId);
        return since > 0 && r.date >= Math.max(since, stats.get(Stats.CHAT_SINCE))
                && (r.row > stats.get(Stats.CHAT_ROW) || r.date > stats.get(Stats.CHAT_DATE));
    }

    /** Those that can be stored now. {@link #settle} comes after they are. */
    public List<Row> ready(List<Row> open, long now) {
        List<Row> rows = new ArrayList<>(open);
        rows.sort(Comparator.comparingLong(r -> r.row));
        List<Row> ready = new ArrayList<>();
        fresh = false;
        settledRow = 0;
        settledDate = 0;
        boolean all = true;
        for (Row r : rows) {
            boolean tooOld = now - r.date > Missed.TOO_OLD_MS;
            if (tooOld || isWhole(r, now)) {
                seen.remove(r.name);
                if (!tooOld) {
                    ready.add(r);
                }
                if (all) {
                    settledRow = Math.max(settledRow, r.row);
                    settledDate = Math.max(settledDate, r.date);
                }
            } else {
                all = false;
            }
        }
        return ready;
    }

    private boolean isWhole(Row r, long now) {
        if (!r.text.isEmpty() && !r.sender.isEmpty()) {
            return true;
        }
        Long first = seen.putIfAbsent(r.name, now);
        long waited = first == null ? 0 : now - first;
        fresh |= waited < LOOK_MS;
        return waited >= (r.parts ? Missed.FRESH_MS : GIVE_UP_MS);
    }

    /** What was ready is safely in the queue, up to the first one that was not. */
    public void settle(Stats stats) throws IOException {
        if (settledRow > stats.get(Stats.CHAT_ROW)) {
            stats.set(Stats.CHAT_ROW, settledRow);
        }
        if (settledDate > stats.get(Stats.CHAT_DATE)) {
            stats.set(Stats.CHAT_DATE, settledDate);
        }
    }

    /** What it is called in the queue. */
    static String id(Row r) {
        return Item.CHAT + Format.id(r.subId, List.of(Format.bytes(r.name)));
    }
}
