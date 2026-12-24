package io.nebulosa.smsbymail.core;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;

/** RCS chats as the messaging app writes them down, for two SIMs of two people. */
public final class ChatsTest {
    private static final long MIN = 60000L;
    private static final long DAY = 1440 * MIN;
    private static final long NOW = 1766437500000L;
    private static final long ON = NOW - 60 * MIN;
    private static final Sim ONE = new Sim(3, 0, "One", "00101");
    private static final Sim TWO = new Sim(5, 1, "Two", "00101");
    private static final String BOT = "shop@rbm.goog";

    private final File dir = AllTests.folder();
    private final Queue queue = new Queue(new File(dir, "q"));
    private Stats stats = new Stats(new File(dir, "stats"), ResTexts.english());
    private Intake intake = new Intake(queue, stats, ResTexts.english());
    private Chats chats = new Chats();
    private final CourierTest.FakeTransport server = new CourierTest.FakeTransport();
    private final List<Chats.Row> store = new ArrayList<>();
    private Config config = Config.parse("smtp.host=h\nfrom=c@example.com");

    public ChatsTest() throws Exception {
        for (Rule r : List.of(new Rule(3, "00101", "One", Arrays.asList("a@example.com")),
                new Rule(5, "00101", "Two", Arrays.asList("b@example.com")))) {
            Config with = config.withRule(r);
            Arrivals.follow(stats, config.rules, with.rules, 0, ON);
            config = with;
        }
    }

    private Chats.Row row(int subId, String from, String text, long at) {
        return put(store.size() + 1, subId, "proto:" + store.size(), from, text, false, at);
    }

    private Chats.Row put(long id, int subId, String name, String from, String text,
            boolean more, long at) {
        Chats.Row r = new Chats.Row(id, subId, name, at / 1000 * 1000);
        r.sender = from;
        r.text = text;
        r.parts = !text.isEmpty() || more;
        r.attached = more;
        store.add(r);
        return r;
    }

    /** What the app does: asks for what is not settled, and stores what is ready. */
    private boolean look(long now) throws Exception {
        Chats.start(stats, store.stream().mapToLong(r -> r.row).max().orElse(0), now);
        List<Chats.Row> open = new ArrayList<>();
        for (Chats.Row r : store) {
            if (config.rules.stream().anyMatch(x -> x.subId == r.subId)
                    && Chats.isOpen(stats, r)) {
                open.add(r);
            }
        }
        List<Chats.Row> ready = chats.ready(open, now);
        for (Chats.Row r : ready) {
            intake.chat(config, r.subId == 3 ? ONE : TWO, r, now);
        }
        chats.settle(stats);
        return chats.fresh;
    }

    private List<String> sent(long now) throws Exception {
        look(now);
        new Courier(queue, stats, server, config, TimeZone.getDefault(), ResTexts.english(),
                () -> 0).pass(now);
        List<String> out = new ArrayList<>();
        for (Mail m : server.accepted) {
            out.add(m.to + "<" + m.body.replace("\n", "|"));
        }
        server.accepted.clear();
        out.sort(null);
        return out;
    }

    /** Another process with the same files. */
    private void restarted() throws Exception {
        stats = new Stats(new File(dir, "stats"), ResTexts.english());
        intake = new Intake(queue, stats, ResTexts.english());
        chats = new Chats();
    }

    public void testWhatWasThereBeforeTheFirstLookIsNeverSent() throws Exception {
        row(3, BOT, "old", NOW - 10 * MIN);
        row(5, BOT, "old", NOW - 1000);
        Check.same(List.of(), sent(NOW));
        restarted();
        Check.same(List.of(), sent(NOW + DAY));
        // Not even if the messaging app writes it down again as a new row.
        put(90, 3, "proto:again", BOT, "old", false, NOW - 10 * MIN);
        Check.same(List.of(), sent(NOW + DAY));
    }

    public void testEachSimsChatGoesToItsOwnPersonOnce() throws Exception {
        sent(NOW);
        row(3, BOT, "for one", NOW + MIN);
        row(5, BOT, "for two", NOW + MIN);
        Check.same(List.of("a@example.com<From: shop@rbm.goog|for one",
                "b@example.com<From: shop@rbm.goog|for two"), sent(NOW + MIN + 2000));
        Check.same(List.of(), sent(NOW + MIN + 3000));
        restarted();
        Check.same(List.of(), sent(NOW + 2 * MIN));
        Check.same(List.of(), sent(NOW + 20 * DAY));
        Check.same(2L, stats.get(Stats.RECEIVED));
        Check.same(0L, stats.get(Stats.LATE));
        Check.same(Arrivals.Proof.NEVER, Arrivals.of(stats, 3));
    }

    public void testAnUnknownLineOrOneThatIsOffGoesNowhere() throws Exception {
        sent(NOW);
        row(-1, BOT, "whose", NOW + MIN);
        row(9, BOT, "off", NOW + MIN);
        Check.same(List.of(), sent(NOW + MIN));
        Check.same(Intake.Outcome.NOT_FORWARDED, intake.chat(config, null, store.get(0), NOW));
        Check.same(0, queue.all().size());
    }

    public void testNothingOfTheTimeASimWasOff() throws Exception {
        sent(NOW);
        Config without = config.switchedOff(3);
        Arrivals.follow(stats, config.rules, without.rules, 0, NOW + MIN);
        Config with = config;
        config = without;
        row(3, BOT, "while off", NOW + 2 * MIN);
        Check.same(List.of(), sent(NOW + 3 * MIN));
        Arrivals.follow(stats, without.rules, with.rules, 0, NOW + 4 * MIN);
        config = with;
        Check.same(List.of(), sent(NOW + 5 * MIN));
        row(3, BOT, "on", NOW + 6 * MIN);
        Check.same(1, sent(NOW + 6 * MIN).size());
    }

    public void testTheSameTextTwiceIsTwoMessages() throws Exception {
        sent(NOW);
        row(3, BOT, "same", NOW + MIN);
        row(3, BOT, "same", NOW + MIN);
        Check.same(2, sent(NOW + MIN).size());
        row(3, BOT, "same", NOW + MIN + 1000);
        Check.same(1, sent(NOW + MIN + 2000).size());
    }

    public void testChangedInPlaceIsNotSentAgain() throws Exception {
        sent(NOW);
        Chats.Row r = row(3, BOT, "first", NOW + MIN);
        Check.same(1, sent(NOW + MIN).size());
        r.text = "edited";
        Check.same(List.of(), sent(NOW + 2 * MIN));
        // The same message under another row, or with another time.
        store.clear();
        put(40, 3, "proto:0", BOT, "first", false, NOW + 3 * MIN);
        Check.same(List.of(), sent(NOW + 3 * MIN));
        Check.same(1, queue.all().size());
    }

    public void testATextThatComesAfterItsRowIsWaitedFor() throws Exception {
        sent(NOW);
        Chats.Row slow = row(3, "", "", NOW + MIN);
        row(3, BOT, "next", NOW + MIN);
        Check.same(List.of("a@example.com<From: shop@rbm.goog|next"), sent(NOW + MIN));
        Check.that(chats.fresh, "look again soon");
        sent(NOW + MIN + Chats.LOOK_MS - 1);
        Check.that(chats.fresh, "and again");
        Check.same(List.of(), sent(NOW + 4 * MIN));
        Check.that(!chats.fresh, "from then on the alarm is enough");
        slow.sender = BOT;
        slow.text = "at last";
        slow.parts = true;
        Check.same(1, sent(NOW + 5 * MIN).size());
        Check.same(List.of(), sent(NOW + 6 * MIN));
        Check.same(2, queue.all().size());
    }

    public void testAnAttachmentGetsOneLine() throws Exception {
        sent(NOW);
        Chats.Row r = put(1, 3, "proto:x", BOT, "", true, NOW + MIN);
        Check.same(List.of(), sent(NOW + MIN));
        String line = ResTexts.english().get(Msg.chat_attachment);
        Check.same(List.of("a@example.com<From: shop@rbm.goog|" + line),
                sent(NOW + MIN + Missed.FRESH_MS));
        put(2, 3, "proto:y", BOT, "look", true, NOW + 2 * MIN);
        Check.same(List.of("a@example.com<From: shop@rbm.goog|look|" + line),
                sent(NOW + 2 * MIN));
        r.text = "a text after all";
        Check.same(List.of(), sent(NOW + 3 * MIN));
    }

    public void testOneWithNothingInItDoesNotWaitForEver() throws Exception {
        sent(NOW);
        put(1, 3, "proto:x", "", "", false, NOW + MIN);
        Check.same(List.of(), sent(NOW + MIN));
        Check.same(1, sent(NOW + MIN + Chats.GIVE_UP_MS).size());
        Check.same(List.of(), sent(NOW + MIN + 2 * Chats.GIVE_UP_MS));
        Check.same(1L, stats.get(Stats.CHAT_ROW));
    }

    public void testFoundLateItSaysSo() throws Exception {
        sent(NOW);
        row(3, BOT, "code", NOW + MIN);
        restarted();
        Check.has(sent(NOW + 7 * MIN).get(0), "SENT LATE");
        Check.same(0L, stats.get(Stats.LATE));
    }

    public void testThePhoneOffForDaysAndItsStoreStartedAgain() throws Exception {
        for (int i = 0; i < 5; i++) {
            row(3, BOT, "old", NOW - MIN);
        }
        sent(NOW);
        row(3, BOT, "a", NOW + MIN);
        Check.same(1, sent(NOW + MIN).size());
        store.clear();
        put(1, 3, "proto:new", BOT, "b", false, NOW + 3 * DAY);
        Check.same(1, sent(NOW + 6 * DAY).size());
        put(2, 3, "proto:newer", BOT, "c", false, NOW + 7 * DAY);
        Check.same(List.of(), sent(NOW + 30 * DAY));
    }

    public void testABlockedSenderIsNotForwarded() throws Exception {
        config = config.edited("rcs.blocked=12345, NEWS.EXAMPLE ,ads@rbm.goog");
        sent(NOW);
        row(3, "12345", "ad", NOW + MIN);
        row(3, "news.example", "news", NOW + MIN);
        row(5, "ads@rbm.goog", "ad", NOW + MIN);
        Check.same(List.of(), sent(NOW + MIN));
        row(3, "1234567", "code", NOW + 2 * MIN);
        Check.same(1, sent(NOW + 2 * MIN).size());
        Check.same(List.of(), sent(NOW + 3 * MIN));
    }

    private Intake.Outcome sms(int subId, String from, String text, long at) throws Exception {
        return intake.accept(config, subId, subId == 3 ? ONE : TWO, "aa" + at, from, text,
                at - 2000, at);
    }

    public void testTheSameMessageByBothWaysIsOneMail() throws Exception {
        sent(NOW);
        // By chat first: also when its text is erased, and in another process.
        row(3, BOT, "Your code is 482913", NOW + MIN);
        Check.same(1, sent(NOW + MIN).size());
        restarted();
        Check.same(Intake.Outcome.REPEATED, sms(3, "22000", "Your code is 482913", NOW + 2 * MIN));
        Check.that(!intake.found(config, ONE, new Missed.Row(7, 3, "22000", NOW + 2 * MIN - 2000,
                NOW + 2 * MIN), "Your code is 482913", NOW + 3 * MIN), "nor from the inbox");
        // By SMS first.
        Check.same(Intake.Outcome.QUEUED, sms(5, "+15550101", "hello", NOW + 4 * MIN));
        row(5, "+15550101", "hello", NOW + 4 * MIN + 5000);
        Check.same(List.of("b@example.com<From: +15550101|hello"), sent(NOW + 5 * MIN));
        Check.same(2, queue.all().size());
        Check.hasNot(QueueTest.everythingOnDisk(new File(dir, "q")), "482913");
    }

    public void testWhatOnlyLooksTheSameIsNotLost() throws Exception {
        sent(NOW);
        row(3, "+15550101", "ok", NOW + MIN);
        Check.same(1, sent(NOW + MIN).size());
        Check.same(Intake.Outcome.QUEUED, sms(3, "+15550102", "ok", NOW + MIN + 1));
        Check.same(Intake.Outcome.QUEUED, sms(5, "+15550101", "ok", NOW + MIN + 2));
        Check.same(Intake.Outcome.QUEUED, sms(3, "+15550101", "no", NOW + MIN + 3));
        Check.same(Intake.Outcome.QUEUED, sms(3, "+15550101", "ok", NOW + 30 * MIN));
    }

    public void testAChatDoesNotPassForAnSmsOfTheInbox() throws Exception {
        sent(NOW);
        row(3, "+15550101", "by chat", NOW + MIN);
        sent(NOW + MIN);
        Missed.Row lost = new Missed.Row(1, 3, "+15550101", NOW + MIN, NOW + MIN);
        Check.same(List.of(lost), new Missed(stats, List.of(lost), queue.all(),
                NOW + 2 * MIN).missing);
    }

    public void testNoTraceOfTheTextStaysForLong() throws Exception {
        sent(NOW);
        row(3, BOT, "secret", NOW + MIN);
        sent(NOW + MIN);
        Check.that(!queue.all().get(0).print.isEmpty(), "for a while");
        stats.set(Stats.INBOX_DATE, NOW + DAY);
        sent(NOW + 20 * MIN);
        Check.same("", queue.all().get(0).print);
    }
}
