package io.nebulosa.smsbymail.core;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TimeZone;

/** The inbox of the phone against what reached the app, for two SIMs of two people. */
public final class MissedTest {
    private static final long MIN = 60000L;
    private static final long DAY = 1440 * MIN;
    private static final long NOW = 1766437500000L;
    private static final long ON = NOW - 60 * MIN;
    private static final Sim ONE = new Sim(3, 0, "One", "00101");
    private static final Sim TWO = new Sim(5, 1, "Two", "00101");

    private final File dir = AllTests.folder();
    private final Queue queue = new Queue(new File(dir, "q"));
    private final Stats stats = new Stats(new File(dir, "stats"), ResTexts.english());
    private final Intake intake = new Intake(queue, stats, ResTexts.english());
    private final List<Missed.Row> inbox = new ArrayList<>();
    private Config config = Config.parse("smtp.host=h\nfrom=c@example.com");

    public MissedTest() throws Exception {
        on(3, "One", "a@example.com", ON);
        on(5, "Two", "b@example.com", ON);
    }

    private void on(int subId, String name, String to, long at) throws Exception {
        Config with = config.withRule(new Rule(subId, "00101", name, Arrays.asList(to)));
        Arrivals.follow(stats, config.rules, with.rules, 0, at);
        config = with;
    }

    private void off(int subId, long at) throws Exception {
        Config without = config.switchedOff(subId);
        Arrivals.follow(stats, config.rules, without.rules, 0, at);
        config = without;
    }

    private Missed.Row row(int subId, String sender, long at) {
        Missed.Row r = new Missed.Row(inbox.size() + 1, subId, sender, at - 2000, at);
        inbox.add(r);
        return r;
    }

    private Intake.Outcome told(int subId, String sender, long at) throws Exception {
        return intake.accept(config, subId, subId == 3 ? ONE : TWO,
                "aa" + subId + sender.replaceAll("[^0-9]", "") + at, sender, "told", at - 2000,
                at + 700);
    }

    /** What the app does: asks for the SIMs that are on, stores what is missing. */
    private List<Missed.Row> look(long now) throws Exception {
        List<Missed.Row> rows = new ArrayList<>();
        long from = Missed.from(stats, config.rules, now);
        for (Missed.Row r : inbox) {
            if (r.date >= from && config.rules.stream().anyMatch(x -> x.subId == r.subId)) {
                rows.add(r);
            }
        }
        Missed m = new Missed(stats, rows, queue.all(), now);
        for (Missed.Row r : m.missing) {
            Check.that(intake.found(config, r.subId == 3 ? ONE : TWO, r, "found", now), "taken");
        }
        m.settle(now);
        return m.missing;
    }

    private void pass(long now) throws Exception {
        new Courier(queue, stats, new CourierTest.FakeTransport(), config, TimeZone.getDefault(),
                ResTexts.english(), () -> 0).pass(now);
    }

    private List<String> waiting() throws Exception {
        List<String> to = new ArrayList<>();
        for (Item i : queue.pending()) {
            to.add(i.sender + ">" + i.deliveries.get(0).to + (i.late ? " late" : ""));
        }
        Collections.sort(to);
        return to;
    }

    public void testWhatNeverCameIsFoundOnce() throws Exception {
        told(3, "+15550101", NOW - 30 * MIN);
        row(3, "+15550101", NOW - 30 * MIN);
        row(3, "+15550102", NOW - 20 * MIN);
        Check.same(1, look(NOW).size());
        Check.same(0, look(NOW + 1).size());
        Check.same(0, look(NOW + DAY).size());
        Check.same(Arrays.asList("+15550101>a@example.com", "+15550102>a@example.com late"),
                waiting());
        Check.same(NOW - 20 * MIN, queue.all().get(1).receivedAt);
        Check.same(1L, stats.get(Stats.LATE));
        Check.same(Arrivals.Proof.BLOCKED, Arrivals.of(stats, 3));
        Check.same(Arrivals.Proof.NEVER, Arrivals.of(stats, 5));
    }

    public void testWhatCameBeforeTheAppWasStartedDoesNotBlameThePhone() throws Exception {
        row(3, "+15550102", NOW - 20 * MIN);
        stats.consented(NOW - 10 * MIN);
        Check.same(1, look(NOW).size());
        Check.same(Arrays.asList("+15550102>a@example.com late"), waiting());
        Check.same(Arrivals.Proof.NEVER, Arrivals.of(stats, 3));
        row(3, "+15550103", NOW - 5 * MIN);
        Check.same(1, look(NOW).size());
        Check.same(Arrivals.Proof.BLOCKED, Arrivals.of(stats, 3));
    }

    public void testEachSimsTextGoesToItsOwnPerson() throws Exception {
        // The same sender writes to both at the same moment, and nobody was told of either.
        row(3, "12345", NOW - 5 * MIN);
        row(5, "12345", NOW - 5 * MIN);
        Check.same(2, look(NOW).size());
        Check.same(Arrays.asList("12345>a@example.com late", "12345>b@example.com late"),
                waiting());
        for (Item i : queue.all()) {
            Check.same(i.subId == 3 ? "a@example.com" : "b@example.com", i.deliveries.get(0).to);
        }
    }

    public void testBothSimsToldAtOnceAreTwoMessages() throws Exception {
        Check.same(Intake.Outcome.QUEUED, told(3, "12345", NOW - 5 * MIN));
        Check.same(Intake.Outcome.QUEUED, told(5, "12345", NOW - 5 * MIN));
        row(3, "12345", NOW - 5 * MIN);
        row(5, "12345", NOW - 5 * MIN);
        Check.same(0, look(NOW).size());
        Check.same(Arrays.asList("12345>a@example.com", "12345>b@example.com"), waiting());
    }

    public void testOneSimToldDoesNotHideTheOther() throws Exception {
        told(3, "12345", NOW - 5 * MIN);
        row(3, "12345", NOW - 5 * MIN);
        row(5, "12345", NOW - 5 * MIN);
        Check.same(5, look(NOW).get(0).subId);
        Check.same(Arrays.asList("12345>a@example.com", "12345>b@example.com late"), waiting());
    }

    public void testNothingFromBeforeTheSimWasSwitchedOn() throws Exception {
        row(3, "+15550101", ON - 1);
        Check.same(0, look(NOW).size());
    }

    public void testNothingOfTheTimeASimWasOff() throws Exception {
        off(3, NOW - 40 * MIN);
        row(3, "+15550101", NOW - 30 * MIN);
        Check.same(0, look(NOW - 25 * MIN).size());
        on(3, "One", "a@example.com", NOW - 20 * MIN);
        Check.same(0, look(NOW - 15 * MIN).size());
        row(3, "+15550101", NOW - 10 * MIN);
        Check.same(1, look(NOW).size());
    }

    public void testANewSimInTheSlotGetsNothingOfTheOld() throws Exception {
        // Another SIM is another subscription, and nobody switched it on.
        row(9, "+15550101", NOW - 5 * MIN);
        Check.same(0, look(NOW).size());
        Check.that(!intake.found(config, new Sim(9, 0, "New", "00101"), inbox.get(0), "x", NOW),
                "it has no address, even if its row were asked for");
        Check.same(0, queue.all().size());
    }

    public void testSwappedSlotsOrASimTakenOutChangeNothing() throws Exception {
        row(3, "+15550101", NOW - 5 * MIN);
        intake.found(config, new Sim(3, 1, "One", "00101"), inbox.get(0), "x", NOW);
        Check.same(Arrays.asList("+15550101>a@example.com late"), waiting());
        row(5, "+15550101", NOW - 4 * MIN);
        intake.found(config, null, inbox.get(1), "x", NOW);
        Check.same("b@example.com", queue.all().get(1).deliveries.get(0).to);
    }

    public void testWhatJustCameIsGivenTime() throws Exception {
        row(3, "+15550101", NOW - 1000);
        Missed m = new Missed(stats, inbox, queue.all(), NOW);
        Check.same(0, m.missing.size());
        Check.that(m.fresh, "look again");
        m.settle(NOW);
        Check.same(1, look(NOW + Missed.FRESH_MS).size());
        // Found within seconds it is in time, and nothing is wrong with the phone.
        Check.same(Arrays.asList("+15550101>a@example.com"), waiting());
        Check.same(0L, stats.get(Stats.LATE));
        Check.same(Arrivals.Proof.NEVER, Arrivals.of(stats, 3));
        // And if the app is told after that, it is not sent twice.
        Check.same(Intake.Outcome.REPEATED, told(3, "+15550101", NOW - 1000));
        Check.same(1, queue.all().size());
    }

    public void testToldAfterItWasFoundWithoutTheTimeOfTheNetwork() throws Exception {
        inbox.add(new Missed.Row(1, 3, "+15550101", 0, NOW - 6000));
        Check.same(1, look(NOW).size());
        Check.same(Intake.Outcome.REPEATED, told(3, "+15550101", NOW));
        Check.same(Intake.Outcome.QUEUED, told(3, "+15550102", NOW));
        Check.same(Intake.Outcome.QUEUED, told(3, "+15550101", NOW + 1000));
    }

    public void testToldAfterAllIsNotSentTwice() throws Exception {
        row(3, "+15550101", NOW - 2 * MIN);
        Check.same(1, look(NOW).size());
        Check.same(Intake.Outcome.REPEATED, told(3, "+15550101", NOW - 2 * MIN));
        Check.same(Intake.Outcome.REPEATED, told(3, "+15550101", NOW - 2 * MIN));
        Check.same(1, queue.all().size());
        // The next one of the same sender is another message.
        Check.same(Intake.Outcome.QUEUED, told(3, "+15550101", NOW + MIN));
    }

    public void testTwoOfTheSameSenderAndOnlyOneCame() throws Exception {
        told(3, "12345", NOW - 5 * MIN);
        row(3, "12345", NOW - 5 * MIN);
        Missed.Row lost = row(3, "12345", NOW - 5 * MIN + 20000);
        Check.same(Arrays.asList(lost), look(NOW));
    }

    public void testOneMoreOfTheSameSenderMinutesLater() throws Exception {
        told(3, "12345", NOW - MIN);
        row(3, "12345", NOW - MIN);
        Check.same(0, look(NOW).size());
        // Nothing tells of the second; the first, long settled, must not pass for it.
        row(3, "12345", NOW + 20000);
        Check.same(1, look(NOW + 30000).size());
        Check.same(2, queue.all().size());
    }

    public void testTheSameWithoutTheTimeOfTheNetwork() throws Exception {
        told(3, "12345", NOW - MIN);
        inbox.add(new Missed.Row(1, 3, "12345", 0, NOW - MIN));
        Check.same(0, look(NOW).size());
        inbox.add(new Missed.Row(2, 3, "12345", 0, NOW + 20000));
        Check.same(1, look(NOW + 30000).size());
    }

    public void testTheNextOneWhenTheFirstWasDeletedFromTheInbox() throws Exception {
        told(3, "12345", NOW - MIN);
        row(3, "12345", NOW - 30000);
        Check.same(1, look(NOW).size());
    }

    public void testAnotherTimeZoneIsNotAnotherMessage() throws Exception {
        told(3, "12345", NOW - 5 * MIN);
        inbox.add(new Missed.Row(1, 3, "12345", NOW - 5 * MIN - 2000 - 6 * 60 * MIN,
                NOW - 5 * MIN));
        Check.same(0, look(NOW).size());
    }

    public void testAMessagingAppThatKeepsNoTimeOfTheNetwork() throws Exception {
        told(3, "+1 555 0101", NOW - 5 * MIN);
        inbox.add(new Missed.Row(1, 3, "5550101", 0, NOW - 5 * MIN));
        inbox.add(new Missed.Row(2, 3, "5550102", 0, NOW - 5 * MIN));
        Check.same(1, look(NOW).size());
    }

    public void testAfterALongTimeOffItGoesBackToTheLastLook() throws Exception {
        row(3, "+15550101", NOW - MIN);
        look(NOW);
        row(3, "+15550102", NOW + MIN);
        row(3, "+15550103", NOW + 6 * DAY);
        Check.same(2, look(NOW + 10 * DAY).size());
        Check.same(0L, stats.get(Stats.LEFT_OUT));
    }

    public void testWhatIsTooOldIsCountedAndNotSent() throws Exception {
        look(NOW);
        row(3, "+15550101", NOW + DAY);
        row(3, "+15550102", NOW + 19 * DAY);
        Check.same(1, look(NOW + 20 * DAY).size());
        Check.same(1L, stats.get(Stats.LEFT_OUT));
        look(NOW + 21 * DAY);
        Check.same(1L, stats.get(Stats.LEFT_OUT));
    }

    public void testWhatWasSentBeforeALongTimeOffIsNotSentAgain() throws Exception {
        stats.lookInInbox(true, NOW);
        look(NOW);
        told(3, "+15550101", NOW + 5 * MIN);
        row(3, "+15550101", NOW + 5 * MIN);
        pass(NOW + 6 * MIN);
        // Ten days off: even if old messages are forgotten before the inbox is looked at.
        pass(NOW + 10 * DAY);
        Check.same(0, look(NOW + 10 * DAY).size());
    }

    public void testTheNumberOfADeletedRowUsedAgain() throws Exception {
        row(3, "+15550101", NOW - 10 * MIN);
        look(NOW);
        inbox.clear();
        row(3, "+15550102", NOW + MIN);
        Check.same(1, look(NOW + 5 * MIN).size());
    }

    public void testAYesAfterANoCountsFromThen() throws Exception {
        stats.lookInInbox(false, NOW - 30 * MIN);
        stats.lookInInbox(true, NOW);
        row(3, "+15550101", NOW - 10 * MIN);
        Missed.Row after = row(3, "+15550102", NOW + MIN);
        Check.same(Arrays.asList(after), look(NOW + 5 * MIN));
    }
}
