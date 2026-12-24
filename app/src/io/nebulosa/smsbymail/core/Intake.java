package io.nebulosa.smsbymail.core;

import java.io.IOException;

/** What happens with a message at the moment it arrives, before any network is involved. */
public final class Intake {
    public enum Outcome {
        QUEUED,
        /** On disk, but the settings could not be read, so nobody knows yet for whom. */
        HELD,
        /** The system announced again a message that was already here, or it came as RCS too. */
        REPEATED,
        NOT_FORWARDED
    }

    private final Queue queue;
    private final Stats stats;
    private final Texts texts;

    public Intake(Queue queue, Stats stats, Texts texts) {
        this.queue = queue;
        this.stats = stats;
        this.texts = texts;
    }

    /**
     * @param sentAt when the message centre got it
     * @param config null when the settings could not be read: the message is held until they can
     */
    public Outcome accept(Config config, int subId, Sim sim, String id, String sender,
            String text, long sentAt, long now) throws IOException {
        synchronized (queue) {
            return store(config, subId, sim, id, sender, text, sentAt, now);
        }
    }

    private Outcome store(Config config, int subId, Sim sim, String id, String sender,
            String text, long sentAt, long now) throws IOException {
        for (Item i : queue.all()) {
            if (i.announced.equals(id) || i.isCopy(false, subId, sender, text, now)) {
                return Outcome.REPEATED;
            }
            if (i.found && i.announced.isEmpty() && (i.sameArrival(subId, sender, sentAt)
                    || i.sentAt == 0 && i.subId == subId && Item.sameSender(i.sender, sender)
                    && Math.abs(i.receivedAt - now) <= Missed.APART_MS)) {
                // It was found in the inbox before Android told: it is on its way already.
                i.announced = id;
                queue.update(i);
                return Outcome.REPEATED;
            }
        }
        Item item;
        if (config == null) {
            item = Item.unrouted(id, now, sim, subId, sender, text);
        } else {
            Router.Decision d = Router.route(subId, sim, config.rules);
            if (d.verdict != Router.Verdict.FORWARD) {
                // Not even stored: nobody asked to forward this SIM.
                stats.received(subId, now);
                stats.notForwarded(subId, sim == null ? texts.get(Msg.unknown_sim) : sim.name,
                        now);
                return Outcome.NOT_FORWARDED;
            }
            item = Item.routed(id, now, subId, d.rule.label, sender, text, d.rule.to);
        }
        item.sentAt = sentAt;
        if (!queue.add(item)) {
            return Outcome.REPEATED;
        }
        stats.received(subId, now);
        return config == null ? Outcome.HELD : Outcome.QUEUED;
    }

    /**
     * A message of the inbox that Android never told about. It goes to the addresses of its own
     * SIM or nowhere.
     */
    public boolean found(Config config, Sim sim, Missed.Row row, String text, long now)
            throws IOException {
        Router.Decision d = Router.route(row.subId, sim, config.rules);
        if (d.verdict != Router.Verdict.FORWARD) {
            return false;
        }
        Item item = Item.routed(Missed.id(row), row.date, row.subId, d.rule.label, row.sender,
                text, d.rule.to);
        item.found = true;
        item.late = row.isLate(now);
        item.sentAt = row.sentAt;
        synchronized (queue) {
            for (Item i : queue.all()) {
                // Android told after all, while this was being looked up.
                if (!i.found && i.sameArrival(row.subId, row.sender, row.sentAt)
                        || i.isCopy(false, row.subId, row.sender, text, row.date)) {
                    return false;
                }
            }
            if (!queue.add(item)) {
                return false;
            }
        }
        stats.received(row.subId, row.date);
        if (item.late) {
            stats.set(Stats.LATE, stats.get(Stats.LATE) + 1);
            // What came before the app was started is no sign of a phone that stops it.
            if (row.date >= stats.get(Stats.CONSENT_AT)) {
                Arrivals.missed(stats, row.subId, now);
            }
        }
        return true;
    }

    /**
     * An RCS message. It says nothing of how the SMS reach the app, so it does not count for that.
     */
    public Outcome chat(Config config, Sim sim, Chats.Row row, long now) throws IOException {
        Router.Decision d = Router.route(row.subId, sim, config.rules);
        if (d.verdict != Router.Verdict.FORWARD || config.isBlocked(row.sender)) {
            return Outcome.NOT_FORWARDED;
        }
        String text = row.text;
        if (row.attached || text.isEmpty()) {
            text += (text.isEmpty() ? "" : "\n") + texts.get(Msg.chat_attachment);
        }
        Item item = Item.routed(Chats.id(row), row.date, row.subId, d.rule.label,
                Format.sender(row.sender, texts), text, d.rule.to);
        item.print = item.printOf(row.text);
        item.late = now - row.date >= Missed.LATE_MS;
        synchronized (queue) {
            for (Item i : queue.all()) {
                if (i.isCopy(true, row.subId, row.sender, row.text, row.date)) {
                    return Outcome.REPEATED;
                }
            }
            if (!queue.add(item)) {
                return Outcome.REPEATED;
            }
        }
        stats.received(row.subId, row.date);
        return Outcome.QUEUED;
    }
}
