package io.nebulosa.smsbymail.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Finds in the phone's inbox the SMS the app was never told about. Some phones do not let an app
 * start when an SMS comes, whatever Android says; the messaging app has the SMS all the same.
 *
 * A row is told apart from the messages that did come by SIM, sender and time. The texts are not
 * compared, so only the ones that are missing need to be read.
 */
public final class Missed {
    /** What came just now may still be on its way to the app. */
    public static final long FRESH_MS = 5 * 1000L;
    /** Found by then it is as good as told. */
    static final long LATE_MS = 60 * 1000L;
    private static final long DAY_MS = 24 * 60 * 60 * 1000L;
    /** Older than this it is of no use to anyone, and the person is told instead. */
    static final long TOO_OLD_MS = 14 * DAY_MS;
    /** The first look goes no further back than what the queue surely remembers. */
    private static final long FIRST_MS = Queue.KEEP_MS - DAY_MS;
    /** Two clocks that wrote down the same arrival differ by less. */
    static final long APART_MS = 2 * 60 * 1000L;

    /** One SMS of the inbox, without its text. */
    public static final class Row {
        public final long row;
        public final int subId;
        final String sender;
        /** When the network's message centre got it; 0 when the messaging app did not keep it. */
        final long sentAt;
        /** When it came to the phone. */
        public final long date;

        public Row(long row, int subId, String sender, long sentAt, long date) {
            this.row = row;
            this.subId = subId;
            this.sender = sender;
            this.sentAt = sentAt;
            this.date = date;
        }

        /** Whether it came so long ago that something kept the app from seeing it. */
        public boolean isLate(long now) {
            return now - date >= LATE_MS;
        }
    }

    public final List<Row> missing = new ArrayList<>();
    public final List<Row> tooOld = new ArrayList<>();
    /** There are some too fresh to tell: look again when {@link #FRESH_MS} went by. */
    public boolean fresh;
    private final Stats stats;
    private long settledRow;
    private long settledDate;

    /** The earliest date worth asking the inbox for. */
    public static long from(Stats stats, List<Rule> rules, long now) {
        long from = Long.MAX_VALUE;
        for (Rule r : rules) {
            long since = Arrivals.since(stats, r.subId);
            from = since == 0 ? from : Math.min(from, since);
        }
        long last = stats.get(Stats.INBOX_DATE);
        // A day of slack: messages may be written down later than they came.
        return Math.max(from, last == 0 ? now - FIRST_MS : last - DAY_MS);
    }

    /**
     * @param rows of the inbox, of the SIMs that are on, from {@link #from}
     * @param items everything the queue remembers
     */
    public Missed(Stats stats, List<Row> rows, List<Item> items, long now) {
        this.stats = stats;
        settledRow = stats.get(Stats.INBOX_ROW);
        settledDate = stats.get(Stats.INBOX_DATE);
        List<Row> open = new ArrayList<>();
        List<Row> closed = new ArrayList<>();
        for (Row r : rows) {
            long since = Arrivals.since(stats, r.subId);
            boolean settled = r.row <= settledRow && r.date <= settledDate;
            if (since > 0 && r.date >= since && !settled) {
                open.add(r);
            } else {
                closed.add(r);
            }
        }
        List<Item> left = new ArrayList<>(items);
        left.removeIf(Item::isChat);
        // First the sure matches, so that none is taken by a neighbour of the same sender. The
        // settled rows take theirs too: else the next SMS of that sender would pass for it.
        List<Row> unmatched = without(left, open);
        for (Row r : without(left, closed)) {
            take(left, i -> near(i, r));
        }
        for (Row r : unmatched) {
            if (take(left, i -> near(i, r))) {
                continue;
            }
            if (now - r.date < FRESH_MS && r.date <= now) {
                fresh = true;
            } else if (now - r.date > TOO_OLD_MS) {
                tooOld.add(r);
            } else {
                missing.add(r);
            }
        }
        for (Row r : open) {
            if (now - r.date >= FRESH_MS) {
                settledRow = Math.max(settledRow, r.row);
                settledDate = Math.max(settledDate, r.date);
            }
        }
    }

    private static List<Row> without(List<Item> left, List<Row> rows) {
        List<Row> unmatched = new ArrayList<>(rows);
        unmatched.removeIf(r -> take(left, i -> i.sameArrival(r.subId, r.sender, r.sentAt)));
        return unmatched;
    }

    private static boolean near(Item i, Row r) {
        return i.subId == r.subId && Item.sameSender(i.sender, r.sender)
                && Math.abs(i.receivedAt - r.date) <= APART_MS && !twoTimes(i.sentAt, r.sentAt);
    }

    /**
     * Two times of the message centre are of two messages, unless they are apart by whole quarters
     * of an hour: one of the apps may have understood its time zone otherwise.
     */
    private static boolean twoTimes(long a, long b) {
        long quarter = 15 * 60 * 1000L;
        long rest = Math.abs(a - b) % quarter;
        return a > 0 && b > 0 && Math.min(rest, quarter - rest) > 1000;
    }

    private static boolean take(List<Item> from, Predicate<Item> which) {
        for (Item i : from) {
            if (which.test(i)) {
                from.remove(i);
                return true;
            }
        }
        return false;
    }

    /** Everything found is safely in the queue: the next look starts after it. */
    public void settle(long now) throws IOException {
        if (settledDate == 0) {
            settledDate = now - FRESH_MS;
        }
        if (settledRow != stats.get(Stats.INBOX_ROW)
                || settledDate != stats.get(Stats.INBOX_DATE)) {
            stats.set(Stats.INBOX_ROW, settledRow);
            stats.set(Stats.INBOX_DATE, settledDate);
        }
        if (!tooOld.isEmpty()) {
            stats.set(Stats.LEFT_OUT, stats.get(Stats.LEFT_OUT) + tooOld.size());
            stats.set(Stats.LEFT_OUT_AT, now);
        }
    }

    /** What the found message is called in the queue: the same however often it is found. */
    static String id(Row r) {
        return "late-" + Format.id(r.subId, List.of((r.row + " " + r.date)
                .getBytes(StandardCharsets.UTF_8)));
    }
}
