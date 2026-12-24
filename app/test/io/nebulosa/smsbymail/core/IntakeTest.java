package io.nebulosa.smsbymail.core;

import java.io.File;
import java.util.Arrays;

public final class IntakeTest {
    private final File dir = AllTests.folder();
    private final Queue queue = new Queue(new File(dir, "q"));
    private final Stats stats = new Stats(new File(dir, "stats"),
            ResTexts.english());
    private final Config config = Config.parse("").withRule(
            new Rule(3, "00101", "Work", Arrays.asList("a@example.com")));
    private final Sim known = new Sim(3, 1, "One", "00101");
    private final Sim other = new Sim(1, 0, "One", "00101");

    public IntakeTest() throws Exception {}

    private Intake.Outcome take(Config c, int subId, Sim sim, String id) throws Exception {
        return new Intake(queue, stats, ResTexts.english())
                .accept(c, subId, sim, id, "+1555", QueueTest.SECRET, 40, 50);
    }

    public void testAKnownSimIsQueuedForItsAddresses() throws Exception {
        Check.same(Intake.Outcome.QUEUED, take(config, 3, known, "aa"));
        Item i = queue.pending().get(0);
        Check.same("a@example.com", i.deliveries.get(0).to);
        Check.same("Work", i.simLabel);
        Check.same(50L, i.receivedAt);
        Check.same(1L, stats.get(Stats.RECEIVED));
    }

    public void testAnUnassignedSimLeavesACountAndNoText() throws Exception {
        Check.same(Intake.Outcome.NOT_FORWARDED, take(config, 1, other, "aa"));
        Check.same(Intake.Outcome.NOT_FORWARDED, take(config, -1, null, "bb"));
        Check.same(0, queue.all().size());
        Check.same(2L, stats.get(Stats.NOT_FORWARDED));
        Check.same(50L, stats.lastFrom(1));
        Check.hasNot(QueueTest.everythingOnDisk(dir.listFiles(File::isDirectory)[0]), "482913");
        Check.hasNot(new String(java.nio.file.Files.readAllBytes(
                new File(dir, "stats").toPath()), "UTF-8"), "482913");
    }

    public void testARepeatedAnnouncementCountsOnce() throws Exception {
        take(config, 3, known, "aa");
        Check.same(Intake.Outcome.REPEATED, take(config, 3, known, "aa"));
        Check.same(1L, stats.get(Stats.RECEIVED));
        Check.same(1, queue.all().size());
    }

    public void testUnreadableSettingsHoldTheMessage() throws Exception {
        Check.same(Intake.Outcome.HELD, take(null, 3, known, "aa"));
        Check.same(Item.State.UNROUTED, queue.pending().get(0).state);
        Check.same("00101", queue.pending().get(0).mccMnc);
    }
}
