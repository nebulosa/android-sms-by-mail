package io.nebulosa.smsbymail.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TimeZone;
import java.util.function.LongSupplier;

/**
 * One pass over the queue: sends what is due and says when to come back. A message leaves the
 * queue only when the server took it, however long that takes; each success is on disk before
 * the next mail starts, so a process killed at any point repeats at most the mail in flight.
 */
public final class Courier {
    private static final long MIN = 60 * 1000L;
    /** Waits after 1, 2, 3... sessions that failed in a row (no network, server down). */
    private static final long[] SESSION_WAITS =
            {MIN / 2, MIN, 2 * MIN, 5 * MIN, 10 * MIN, 20 * MIN, 30 * MIN};
    /** Waits after the server refused one mail 1, 2, 3... times. */
    private static final long[] MAIL_WAITS =
            {MIN, 5 * MIN, 15 * MIN, 60 * MIN, 180 * MIN, 360 * MIN};
    private static final long DAY = 24 * 60 * MIN;

    private final Queue queue;
    private final Stats stats;
    private final Transport transport;
    private final Config config;
    private final TimeZone zone;
    private final LongSupplier ticks;
    private final Texts texts;

    /** A delivery with the message it belongs to. */
    private static final class Job {
        final Item item;
        final Item.Delivery delivery;

        Job(Item item, Item.Delivery delivery) {
            this.item = item;
            this.delivery = delivery;
        }
    }

    /** @param ticks milliseconds that only go forward: a round of many mails takes a while */
    public Courier(Queue queue, Stats stats, Transport transport, Config config, TimeZone zone,
            Texts texts, LongSupplier ticks) {
        this.queue = queue;
        this.stats = stats;
        this.transport = transport;
        this.config = config;
        this.zone = zone;
        this.texts = texts;
        this.ticks = ticks;
    }

    /** @return when the next pass is needed, or 0 when only a new message gives more to do */
    public long pass(long now) throws IOException {
        long began = ticks.getAsLong();
        // What the inbox was not compared with yet must be remembered, or it would go out again.
        long looked = stats.get(Stats.INBOX) == Stats.NO ? 0 : stats.get(Stats.INBOX_DATE);
        queue.prune(looked == 0 ? now : Math.min(now, looked + DAY));
        routeHeld(now);
        if (!config.canSend()) {
            if (!queue.pending().isEmpty()) {
                stats.error(texts.get(Msg.err_no_server), now);
            }
            return 0;
        }
        List<Job> due = new ArrayList<>();
        for (Job j : waiting()) {
            // A time further away than the longest wait was set by a clock that was wrong.
            if (j.delivery.nextAt <= now
                    || j.delivery.nextAt - now > MAIL_WAITS[MAIL_WAITS.length - 1]) {
                due.add(j);
            }
        }
        long retryAt = due.isEmpty() ? 0 : send(due, now, began);
        long next = 0;
        for (Job j : waiting()) {
            next = sooner(next, Math.max(j.delivery.nextAt, retryAt));
        }
        return next;
    }

    private static long sooner(long a, long b) {
        return a == 0 ? b : b == 0 ? a : Math.min(a, b);
    }

    /** Messages that came while the settings could not be read get their addresses now. */
    private void routeHeld(long now) throws IOException {
        for (Item i : queue.pending()) {
            if (i.state != Item.State.UNROUTED) {
                continue;
            }
            Router.Decision d = Router.route(i.subId,
                    new Sim(i.subId, -1, i.simLabel, i.mccMnc), config.rules);
            if (d.verdict == Router.Verdict.FORWARD) {
                i.addressTo(d.rule.to);
            } else {
                stats.notForwarded(i.subId, i.simLabel, now);
                i.addressTo(List.of());
            }
            queue.update(i);
        }
    }

    private List<Job> waiting() throws IOException {
        List<Job> jobs = new ArrayList<>();
        for (Item i : queue.pending()) {
            for (Item.Delivery d : i.deliveries) {
                if (d.sentAt == 0) {
                    jobs.add(new Job(i, d));
                }
            }
        }
        // Oldest first, but one that broke the connection lets the others go before it.
        jobs.sort(Comparator.comparingInt((Job j) -> j.delivery.broke));
        return jobs;
    }

    /** @return when to try again if the session failed, else 0 */
    private long send(List<Job> due, long now, long began) throws IOException {
        Job current = null;
        try {
            Transport.Session session = transport.open();
            try {
                for (Job j : due) {
                    current = j;
                    sendOne(session, j, now - began);
                }
                current = null;
            } finally {
                goodbye(session);
            }
            stats.sessionWorked();
            return 0;
        } catch (TransportException e) {
            if (current != null) {
                current.delivery.broke++;
                current.delivery.error = e.getMessage();
                queue.update(current.item);
            }
            stats.sessionFailed(e.kind == TransportException.Kind.LOGIN, now);
            stats.error(e.getMessage(), now);
            return now + wait(SESSION_WAITS, stats.get(Stats.FAILED_SESSIONS));
        }
    }

    private void goodbye(Transport.Session session) throws IOException {
        try {
            session.close();
        } catch (IOException e) {
            stats.badGoodbye();
        }
    }

    /** @param start what to add to the ticks to have the time */
    private void sendOne(Transport.Session session, Job j, long start)
            throws TransportException, IOException {
        Item i = j.item;
        Item.Delivery d = j.delivery;
        try {
            session.send(mail(i, d, start + ticks.getAsLong()));
        } catch (TransportException e) {
            if (e.kind != TransportException.Kind.MAIL) {
                throw e;
            }
            long now = start + ticks.getAsLong();
            d.attempts++;
            d.nextAt = now + wait(MAIL_WAITS, d.attempts);
            d.error = e.getMessage();
            queue.update(i);
            stats.error(e.getMessage(), now);
            return;
        }
        long now = start + ticks.getAsLong();
        d.sentAt = now;
        d.error = "";
        queue.update(i);
        stats.sent(now);
    }

    private Mail mail(Item i, Item.Delivery d, long now) {
        String id = i.id + "-" + Integer.toHexString(d.to.hashCode());
        String subject = Format.subject(config.subject, i.sender, i.receivedAt, zone, texts);
        String body = Format.body(i.sender, i.body, texts);
        return new Mail(config.from, d.to,
                i.late ? texts.get(Msg.late_subject, subject) : subject,
                i.late ? Format.late(i.receivedAt, now, zone, texts) + "\n\n" + body : body,
                id, i.receivedAt);
    }

    private static long wait(long[] waits, long failures) {
        return waits[(int) Math.min(waits.length, Math.max(1, failures)) - 1];
    }
}
