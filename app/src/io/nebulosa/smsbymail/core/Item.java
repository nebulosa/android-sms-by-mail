package io.nebulosa.smsbymail.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/** One message in the queue and what happened with each of its addresses. */
public final class Item {
    public enum State {
        /** Kept while the settings could not be read; the next pass routes it. */
        UNROUTED,
        PENDING,
        /** Nothing left to do. The text is gone; the rest stays as history and to spot repeats. */
        DONE
    }

    /** One address. */
    public static final class Delivery {
        public final String to;
        /** 0 until the mail server took it. */
        public long sentAt;
        int attempts;
        long nextAt;
        /** How many times the connection broke while this one was being sent. */
        int broke;
        public String error = "";

        /** The server said no to this very mail at least once, and it still waits. */
        public boolean refused() {
            return sentAt == 0 && attempts > 0;
        }

        Delivery(String to) {
            this.to = to;
        }
    }

    /** How the name of an RCS message begins. */
    static final String CHAT = "rcs-";
    /** A message may come as RCS and again as SMS within this time. */
    static final long COPY_MS = 10 * 60 * 1000L;

    public final String id;
    public final long receivedAt;
    public final int subId;
    public final String simLabel;
    final String mccMnc;
    public final String sender;
    String body;
    State state;
    /** When the network's message centre got it; 0 when it is not known. */
    long sentAt;
    /** Found in the inbox: Android had not told the app about it. */
    boolean found;
    /** And not at once: the mail says so. */
    boolean late;
    /** Its identity in the announcement that came after all, or "". */
    String announced = "";
    /** To know the same text again once it is erased; it goes too, after {@link #COPY_MS}. */
    String print = "";
    public final List<Delivery> deliveries = new ArrayList<>();

    private Item(String id, long receivedAt, int subId, String simLabel, String mccMnc,
            String sender, String body, State state) {
        this.id = id;
        this.receivedAt = receivedAt;
        this.subId = subId;
        this.simLabel = simLabel;
        this.mccMnc = mccMnc;
        this.sender = sender;
        this.body = body;
        this.state = state;
    }

    public static Item routed(String id, long at, int subId, String simLabel, String sender,
            String body, List<String> to) {
        Item i = new Item(id, at, subId, simLabel, "", sender, body, State.PENDING);
        i.print = i.printOf(body);
        i.addressTo(to);
        return i;
    }

    /** One that Android holds until the phone is unlocked. */
    public static Item waiting(String id, long at, int subId, Rule rule, String sender,
            String body, long sentAt) {
        Item i = routed(id, at, subId, rule.label, sender, body, rule.to);
        i.sentAt = sentAt;
        return i;
    }

    public static Item unrouted(String id, long at, Sim sim, int subId, String sender,
            String body) {
        Item i = new Item(id, at, subId, sim == null ? "" : sim.name,
                sim == null ? "" : sim.mccMnc, sender, body, State.UNROUTED);
        i.print = i.printOf(body);
        return i;
    }

    boolean isChat() {
        return id.startsWith(CHAT);
    }

    /** Each message has its own for the same text. */
    String printOf(String text) {
        return text.isEmpty() ? "" : Format.id(subId, List.of(Format.bytes(id),
                Format.bytes(text)));
    }

    /**
     * Whether that one, which came the other way, is this very message. A business writes as
     * name@host in RCS and with a number in SMS, so there the text alone decides.
     */
    boolean isCopy(boolean chat, int sub, String from, String text, long at) {
        String business = chat ? from : sender;
        return chat != isChat() && subId == sub && Math.abs(receivedAt - at) <= COPY_MS
                && !print.isEmpty() && print.equals(printOf(text))
                && (business.contains("@") || sameSender(sender, from));
    }

    /** The time of the message centre is the same wherever the message is written down. */
    boolean sameArrival(int sub, String from, long sent) {
        return subId == sub && sent > 0 && Math.abs(sentAt - sent) < 1000
                && sameSender(sender, from);
    }

    /** With or without the country in front. */
    static boolean sameSender(String a, String b) {
        String x = a.replaceAll("[^0-9]", "");
        String y = b.replaceAll("[^0-9]", "");
        return a.equals(b) || Math.min(x.length(), y.length()) >= 7
                && a.matches("[+0-9 ()-]+") && b.matches("[+0-9 ()-]+")
                && (x.endsWith(y) || y.endsWith(x));
    }

    final void addressTo(List<String> to) {
        for (String a : to) {
            deliveries.add(new Delivery(a));
        }
        state = State.PENDING;
    }

    public boolean isLate() {
        return late;
    }

    public boolean isDone() {
        return state == State.DONE;
    }

    /** Settles the state: with no address left to serve, the text is erased. */
    void settle() {
        if (state == State.UNROUTED) {
            return;
        }
        for (Delivery d : deliveries) {
            if (d.sentAt == 0) {
                return;
            }
        }
        state = State.DONE;
        body = "";
    }

    byte[] toBytes() throws IOException {
        Properties p = new Properties();
        p.setProperty("receivedAt", Long.toString(receivedAt));
        p.setProperty("subId", Integer.toString(subId));
        p.setProperty("sim", simLabel);
        p.setProperty("mccMnc", mccMnc);
        p.setProperty("sender", sender);
        p.setProperty("body", body);
        p.setProperty("state", state.name());
        p.setProperty("sentAt", Long.toString(sentAt));
        p.setProperty("found", Boolean.toString(found));
        p.setProperty("late", Boolean.toString(late));
        p.setProperty("announced", announced);
        p.setProperty("print", print);
        p.setProperty("deliveries", Integer.toString(deliveries.size()));
        for (int i = 0; i < deliveries.size(); i++) {
            Delivery d = deliveries.get(i);
            p.setProperty(i + ".to", d.to);
            p.setProperty(i + ".sentAt", Long.toString(d.sentAt));
            p.setProperty(i + ".attempts", Integer.toString(d.attempts));
            p.setProperty(i + ".nextAt", Long.toString(d.nextAt));
            p.setProperty(i + ".broke", Integer.toString(d.broke));
            p.setProperty(i + ".error", d.error);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        p.store(out, null);
        return out.toByteArray();
    }

    /** @throws IllegalArgumentException when the file is damaged */
    static Item fromBytes(String id, byte[] bytes) throws IOException {
        Properties p = new Properties();
        p.load(new ByteArrayInputStream(bytes));
        Item i = new Item(id, Long.parseLong(field(p, "receivedAt")),
                Integer.parseInt(field(p, "subId")), field(p, "sim"), field(p, "mccMnc"),
                field(p, "sender"), field(p, "body"), State.valueOf(field(p, "state")));
        // What is not known is left at its plainest.
        i.sentAt = Long.parseLong(p.getProperty("sentAt", "0"));
        i.late = Boolean.parseBoolean(p.getProperty("late", "false"));
        i.found = Boolean.parseBoolean(p.getProperty("found", Boolean.toString(i.late)));
        i.announced = p.getProperty("announced", "");
        i.print = p.getProperty("print", "");
        int n = Integer.parseInt(field(p, "deliveries"));
        for (int k = 0; k < n; k++) {
            Delivery d = new Delivery(field(p, k + ".to"));
            d.sentAt = Long.parseLong(field(p, k + ".sentAt"));
            d.attempts = Integer.parseInt(field(p, k + ".attempts"));
            d.nextAt = Long.parseLong(field(p, k + ".nextAt"));
            d.broke = Integer.parseInt(field(p, k + ".broke"));
            d.error = field(p, k + ".error");
            i.deliveries.add(d);
        }
        return i;
    }

    private static String field(Properties p, String key) {
        String v = p.getProperty(key);
        if (v == null) {
            throw new IllegalArgumentException("no " + key);
        }
        return v;
    }
}
