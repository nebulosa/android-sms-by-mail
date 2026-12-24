package io.nebulosa.smsbymail.core;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The messages sent before the phone is unlocked for the first time. This queue lies where the
 * PIN does not protect it, so it is sealed and has no texts, not even while they wait: they are
 * given to it again in every process, and what has none is not sent.
 */
public final class Ledger extends Queue {
    /** Encrypts with a key that stays in the phone's chip. */
    public interface Seal {
        byte[] close(byte[] plain) throws IOException;

        /** @throws IllegalArgumentException when the bytes are damaged */
        byte[] open(byte[] sealed) throws IOException;
    }

    private static final long DAY = 24 * 60 * 60 * 1000L;

    private final Seal seal;
    private final Map<String, String> texts = new HashMap<>();

    public Ledger(File dir, Seal seal) throws IOException {
        super(dir);
        this.seal = seal;
    }

    /** Before {@link #add}, and again after the process ended. */
    public synchronized void text(String id, String text) {
        texts.put(id, text);
    }

    @Override
    byte[] pack(Item item) throws IOException {
        String text = item.body;
        item.body = "";
        try {
            return seal.close(item.toBytes());
        } finally {
            item.body = text;
        }
    }

    @Override
    Item unpack(String id, byte[] bytes) throws IOException {
        Item item = Item.fromBytes(id, seal.open(bytes));
        item.body = texts.getOrDefault(id, "");
        return item;
    }

    @Override
    public synchronized List<Item> pending() throws IOException {
        List<Item> items = super.pending();
        items.removeIf(i -> !texts.containsKey(i.id));
        return items;
    }

    /**
     * The phone is unlocked: the queue learns what went out already, and Android can announce it
     * again. What was not sent is left to the queue, which gets it with that announcement; until
     * then it stays here if one of its addresses has it.
     *
     * @return how many messages went out before the unlock
     */
    public synchronized int mergeInto(Queue queue, Stats stats, long now) throws IOException {
        int out = 0;
        synchronized (queue) {
            List<Item> known = queue.all();
            for (Item e : all()) {
                Item same = same(known, e);
                if (same != null && same.state == Item.State.UNROUTED) {
                    continue;
                }
                if (same != null) {
                    known.remove(same);
                    copy(e, same);
                    queue.update(same);
                } else if (e.isDone()) {
                    queue.add(e);
                    stats.received(e.subId, e.receivedAt);
                } else if (sent(e) > 0 && now - e.receivedAt < DAY) {
                    continue;
                }
                for (Item.Delivery d : e.deliveries) {
                    if (d.sentAt > 0) {
                        stats.sent(d.sentAt);
                    }
                }
                out += sent(e) > 0 ? 1 : 0;
                forget(e);
            }
        }
        return out;
    }

    private static int sent(Item i) {
        int n = 0;
        for (Item.Delivery d : i.deliveries) {
            n += d.sentAt > 0 ? 1 : 0;
        }
        return n;
    }

    /** Android announces the very same message; one found in the inbox has another name. */
    private static Item same(List<Item> known, Item e) {
        for (Item i : known) {
            if (i.id.equals(e.id) || i.announced.equals(e.id)) {
                return i;
            }
        }
        for (Item i : known) {
            if (i.found && i.announced.isEmpty() && i.sameArrival(e.subId, e.sender, e.sentAt)) {
                i.announced = e.id;
                return i;
            }
        }
        return null;
    }

    private static void copy(Item from, Item to) {
        for (Item.Delivery a : from.deliveries) {
            for (Item.Delivery b : to.deliveries) {
                if (a.to.equals(b.to) && a.sentAt > 0 && b.sentAt == 0) {
                    b.sentAt = a.sentAt;
                    b.error = "";
                }
            }
        }
    }

    /** What the queue had lately: not to be sent again before the unlock. */
    public static List<String> known(Queue queue, long now) throws IOException {
        List<String> ids = new ArrayList<>();
        for (Item i : queue.all()) {
            if (now - i.receivedAt < 3 * DAY) {
                ids.add(i.announced.isEmpty() ? i.id : i.announced);
            }
        }
        return ids.subList(Math.max(0, ids.size() - 200), ids.size());
    }
}
