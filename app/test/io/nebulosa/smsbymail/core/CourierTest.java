package io.nebulosa.smsbymail.core;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/** The send pass against a transport that fails on demand. */
public final class CourierTest {
    private static final long MIN = 60000L;
    private static final long EPOCH = 1000L;
    private static final TimeZone ZONE = TimeZone.getTimeZone("Etc/GMT+6");

    /** Records what it accepted and refuses what the test told it to. */
    static final class FakeTransport implements Transport {
        final List<Mail> accepted = new ArrayList<>();
        Runnable sent = () -> { };
        final Map<String, TransportException> refuse = new HashMap<>();
        TransportException down;
        TransportException breakAfter;
        int opened;

        @Override
        public Session open() throws TransportException {
            opened++;
            if (down != null) {
                throw down;
            }
            return new Session() {
                @Override
                public void send(Mail mail) throws TransportException {
                    if (refuse.containsKey(mail.to)) {
                        throw refuse.get(mail.to);
                    }
                    if (breakAfter != null && !accepted.isEmpty()) {
                        throw breakAfter;
                    }
                    accepted.add(mail);
                    sent.run();
                }

                @Override
                public void close() {}
            };
        }

        List<String> to() {
            List<String> to = new ArrayList<>();
            for (Mail m : accepted) {
                to.add(m.to);
            }
            return to;
        }
    }

    private final Texts texts = ResTexts.english();
    private final File dir = AllTests.folder();
    private final FakeTransport net = new FakeTransport();
    private final Config config = Config.parse("smtp.host=h\nfrom=c@example.com\n")
            .withRule(new Rule(3, "", "One", Arrays.asList("a@example.com")));
    private long ticks = 7;
    private Queue queue = new Queue(new File(dir, "q"));
    private Stats stats = new Stats(new File(dir, "stats"), texts);

    public CourierTest() throws Exception {}

    /** With a small time of its own: 0 is the moment EPOCH, and also "no next pass". */
    private long pass(long now) throws Exception {
        long next = pass(EPOCH + now, config);
        return next == 0 ? 0 : next - EPOCH;
    }

    private long pass(long now, Config c) throws Exception {
        return new Courier(queue, stats, net, c, ZONE, texts, () -> ticks).pass(now);
    }

    /** What a killed process leaves: only the files. */
    private void restart() throws Exception {
        queue = new Queue(new File(dir, "q"));
        stats = new Stats(new File(dir, "stats"), texts);
    }

    private static TransportException broken() {
        return new TransportException(TransportException.Kind.SESSION, "no network", null);
    }

    private static TransportException refused() {
        return new TransportException(TransportException.Kind.MAIL, "550 no", null);
    }

    public void testSendsOnceToEachAddress() throws Exception {
        queue.add(QueueTest.item("aa", 1, "a@example.com", "b@example.com"));
        Check.same(0L, pass(10));
        Check.same(Arrays.asList("a@example.com", "b@example.com"), net.to());
        Check.has(net.accepted.get(0).body, "From: +1555\n" + QueueTest.SECRET);
        restart();
        pass(20);
        Check.same(2, net.accepted.size());
        Check.same(2L, stats.get(Stats.SENT));
    }

    public void testEachMailHasTheTimeItWentOut() throws Exception {
        queue.add(QueueTest.item("aa", 1, "a@example.com", "b@example.com"));
        net.sent = () -> ticks += 4000;
        pass(10);
        Check.same(EPOCH + 4010, queue.all().get(0).deliveries.get(0).sentAt);
        Check.same(EPOCH + 8010, queue.all().get(0).deliveries.get(1).sentAt);
        Check.same(EPOCH + 8010, stats.get(Stats.SENT_AT));
    }

    public void testARefusedLoginIsRememberedUntilASessionWorks() throws Exception {
        queue.add(QueueTest.item("aa", 1, "a@example.com"));
        net.down = new TransportException(TransportException.Kind.LOGIN, "no", null);
        long next = pass(10);
        Check.that(next > 10, "it goes on trying");
        restart();
        Check.same(1L, stats.get(Stats.LOGIN_REFUSED));
        Check.same(1, queue.pending().size());
        net.down = null;
        pass(next);
        Check.same(0L, stats.get(Stats.LOGIN_REFUSED));
        Check.same(1, net.accepted.size());
    }

    public void testNothingToDoOpensNoConnection() throws Exception {
        Check.same(0L, pass(10));
        Check.same(0, net.opened);
    }

    public void testOfflineKeepsEverythingAndBacksOffAcrossRestarts() throws Exception {
        queue.add(QueueTest.item("aa", 1, "a@example.com"));
        net.down = broken();
        long now = 0;
        long last = 0;
        for (int i = 0; i < 12; i++) {
            long next = pass(now);
            long wait = next - now;
            Check.that(wait >= last, "the wait grows: " + wait + " after " + last);
            Check.that(wait <= 30 * MIN, "and is capped");
            last = wait;
            now = next;
            restart();
        }
        Check.same(30 * MIN, last);
        Check.same("no network", stats.lastError());
        net.down = null;
        Check.same(0L, pass(now));
        Check.same(1, net.accepted.size());
        Check.same(0L, stats.get(Stats.FAILED_SESSIONS));
    }

    public void testABrokenConnectionResendsOnlyWhatIsMissing() throws Exception {
        queue.add(QueueTest.item("aa", 1, "a@example.com", "b@example.com"));
        queue.add(QueueTest.item("bb", 2, "a@example.com"));
        net.breakAfter = broken();
        Check.same(30000L, pass(0));
        Check.same(Arrays.asList("a@example.com"), net.to());
        net.breakAfter = null;
        restart();
        pass(30000);
        // The address that was being served when it broke goes last this time.
        Check.same(Arrays.asList("a@example.com", "a@example.com", "b@example.com"), net.to());
    }

    public void testAMailThatAlwaysBreaksTheConnectionHoldsNobodyElse() throws Exception {
        queue.add(QueueTest.item("aa", 1, "bad@example.com"));
        queue.add(QueueTest.item("bb", 2, "a@example.com"));
        net.refuse.put("bad@example.com", broken());
        pass(0);
        Check.same(0, net.accepted.size());
        pass(30000);
        Check.same(Arrays.asList("a@example.com"), net.to());
        Check.same(1, queue.pending().size());
    }

    public void testAClockThatJumpedBackHoldsNothing() throws Exception {
        long years = 5 * 365 * 1440 * MIN;
        queue.add(QueueTest.item("aa", 1, "a@example.com"));
        net.refuse.put("a@example.com", refused());
        pass(1766415600000L + years, config);
        net.refuse.clear();
        long next = pass(1766415600000L + 1, config);
        Check.same(Arrays.asList("a@example.com"), net.to());
        Check.same(0L, next);
    }

    public void testOneRefusedAddressHoldsNobodyElse() throws Exception {
        queue.add(QueueTest.item("aa", 1, "bad@example.com", "a@example.com"));
        queue.add(QueueTest.item("bb", 2, "a@example.com"));
        net.refuse.put("bad@example.com", refused());
        long next = pass(0);
        Check.same(Arrays.asList("a@example.com", "a@example.com"), net.to());
        Check.that(next > 0, "it is tried again later");
        Check.same(1, queue.pending().size());
        Check.same("550 no", queue.pending().get(0).deliveries.get(0).error);
        // Not before its own time, although other mail goes out.
        queue.add(QueueTest.item("cc", 3, "a@example.com"));
        net.refuse.clear();
        Check.same(next, pass(1));
        Check.same(3, net.accepted.size());
        Check.same(0L, pass(next));
        Check.same("bad@example.com", net.to().get(3));
    }

    public void testARefusedMessageIsNeverGivenUp() throws Exception {
        queue.add(QueueTest.item("aa", 1, "bad@example.com"));
        net.refuse.put("bad@example.com", refused());
        long now = 0;
        for (int i = 0; i < 20; i++) {
            long next = pass(now);
            Check.that(next > now && next - now <= 6 * 60 * MIN, "next try at " + next);
            now = next;
        }
        Check.same(QueueTest.SECRET, queue.pending().get(0).body);
    }

    public void testRetriesKeepTheSameMessageId() throws Exception {
        queue.add(QueueTest.item("aa", 1, "a@example.com", "b@example.com"));
        pass(0);
        String first = net.accepted.get(0).id;
        Check.that(!first.equals(net.accepted.get(1).id), "one id per address");
        File other = AllTests.folder();
        Queue again = new Queue(other);
        again.add(QueueTest.item("aa", 1, "a@example.com"));
        new Courier(again, stats, net, config, ZONE, texts, () -> 0).pass(5);
        Check.same(first, net.accepted.get(2).id);
    }

    public void testMessageHeldWhileSettingsWereUnreadable() throws Exception {
        queue.add(Item.unrouted("aa", 1, new Sim(3, 0, "One", ""), 3, "+1555", "one"));
        queue.add(Item.unrouted("bb", 2, null, 9, "+1555", "other " + QueueTest.SECRET));
        pass(10);
        Check.same(Arrays.asList("a@example.com"), net.to());
        Check.same(0, queue.pending().size());
        Check.same(1L, stats.get(Stats.NOT_FORWARDED));
        Check.hasNot(QueueTest.everythingOnDisk(new File(dir, "q")), "482913");
    }

    public void testALateOneSaysSoAndWhenItReallyCame() throws Exception {
        long came = 1766437500000L; // 2025-12-22 15:05 there
        Item i = QueueTest.item("late-1", came, "a@example.com");
        i.late = true;
        queue.add(i);
        restart();
        pass(came + 72 * MIN, config);
        Mail m = net.accepted.get(0);
        Check.same("[SMS by Mail] SMS from +1555 - 12/22 PM 03:05 - SENT LATE", m.subject);
        Check.has(m.body, "It came to the phone on 12/22 PM 03:05 and goes out on 12/22 PM 04:17: "
                + "1 h 12 min late");
        Check.has(m.body, "From: +1555\n" + QueueTest.SECRET);
    }

    public void testSeveralTriesInTheSameSecondsAreOneFailure() throws Exception {
        queue.add(QueueTest.item("aa", 1, "a@example.com"));
        net.down = broken();
        long wait = pass(10) - 10;
        for (int i = 1; i <= 5; i++) {
            Check.same(wait, pass(10 + i * 1000) - 10 - i * 1000);
        }
        Check.same(1L, stats.get(Stats.FAILED_SESSIONS));
        Check.that(pass(10 + MIN) - 10 - MIN > wait, "a minute later it is another one");
    }

    public void testWithoutServerSettingsMessagesWait() throws Exception {
        queue.add(QueueTest.item("aa", 1, "a@example.com"));
        pass(5, Config.parse(""));
        Check.same(0, net.opened);
        Check.same(1, queue.pending().size());
        Check.has(stats.lastError(), "mail server");
    }
}
