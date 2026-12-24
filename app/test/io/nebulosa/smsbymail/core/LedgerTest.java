package io.nebulosa.smsbymail.core;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;

/** Before the first unlock: what waits, what is sent, and that it is not sent again after it. */
public final class LedgerTest {
    private static final long NOW = 1_750_000_000_000L;
    private static final Sim ONE = new Sim(3, 0, "One", "00101");

    private final Texts texts = ResTexts.english();
    private final File dir = AllTests.folder();
    /** Turns every byte around: enough to see that all of it goes through the seal. */
    private final Ledger.Seal seal = new Ledger.Seal() {
        @Override
        public byte[] close(byte[] plain) {
            byte[] b = plain.clone();
            for (int i = 0; i < b.length; i++) {
                b[i] ^= 0x55;
            }
            return b;
        }

        @Override
        public byte[] open(byte[] sealed) {
            return close(sealed);
        }
    };
    private final CourierTest.FakeTransport net = new CourierTest.FakeTransport();
    private final Rule rule = new Rule(3, "00101", "One",
            Arrays.asList("a@example.com", "b@example.com"));
    private final Config config = Config.parse("smtp.host=h\nsmtp.password=secret\n"
            + "from=c@example.com\ncontacts=other@example.com\n").withRule(rule);
    private final Queue queue = new Queue(new File(dir, "q"));
    private final Stats stats = new Stats(new File(dir, "stats"), texts);
    private Ledger ledger = new Ledger(new File(dir, "early"), seal);

    public LedgerTest() throws Exception {}

    private void early(String id, String text) throws Exception {
        ledger.text(id, text);
        ledger.add(Item.waiting(id, NOW, 3, rule, "+15550101", text, NOW - 2000));
    }

    private void pass(Queue q, long now) throws Exception {
        new Courier(q, new Stats(null, texts), net, config, TimeZone.getDefault(), texts, () -> 0)
                .pass(now);
    }

    private Intake.Outcome told(String id, String text) throws Exception {
        return new Intake(queue, stats, texts).accept(config, 3, ONE, id, "+15550101", text,
                NOW - 2000, NOW + 60_000);
    }

    private String files() throws Exception {
        StringBuilder all = new StringBuilder();
        for (File f : new File(dir, "early").listFiles()) {
            all.append(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            all.append(new String(seal.open(Files.readAllBytes(f.toPath())),
                    StandardCharsets.UTF_8));
        }
        return all.toString();
    }

    public void testSentBeforeTheUnlockAndNotAgainAfterIt() throws Exception {
        early("aa", "code 1");
        pass(ledger, NOW);
        Check.same(Arrays.asList("a@example.com", "b@example.com"), net.to());
        Check.has(net.accepted.get(0).body, "code 1");
        Check.same(1, ledger.mergeInto(queue, stats, NOW));
        Check.same(0, ledger.all().size());
        Check.same(Intake.Outcome.REPEATED, told("aa", "code 1"));
        pass(queue, NOW + 60_000);
        Check.same(2, net.accepted.size());
        Check.same(1L, stats.get(Stats.RECEIVED));
        Check.same(2L, stats.get(Stats.SENT));
        // Another one of the same sender in the same second is another message.
        Check.same(Intake.Outcome.QUEUED, told("bb", "code 2"));
    }

    public void testAnnouncedBeforeTheQueueLearnsIt() throws Exception {
        early("aa", "code 1");
        pass(ledger, NOW);
        Check.same(Intake.Outcome.QUEUED, told("aa", "code 1"));
        ledger.mergeInto(queue, stats, NOW);
        pass(queue, NOW + 60_000);
        Check.same(2, net.accepted.size());
        Check.that(queue.all().get(0).isDone(), "nothing is left to send");
    }

    public void testFoundInTheInboxBeforeTheQueueLearnsIt() throws Exception {
        early("aa", "code 1");
        pass(ledger, NOW);
        new Intake(queue, stats, texts).found(config, ONE,
                new Missed.Row(1, 3, "5550101", NOW - 2000, NOW + 60_000), "code 1", NOW + 66_000);
        ledger.mergeInto(queue, stats, NOW);
        pass(queue, NOW + 70_000);
        Check.same(2, net.accepted.size());
        Check.same(Intake.Outcome.REPEATED, told("aa", "code 1"));
    }

    public void testOnlyTheAddressThatHasItIsLeftOut() throws Exception {
        net.refuse.put("b@example.com",
                new TransportException(TransportException.Kind.MAIL, "550 no", null));
        early("aa", "code 1");
        pass(ledger, NOW);
        net.refuse.clear();
        Check.same(0, ledger.mergeInto(queue, stats, NOW));
        Check.same(0, queue.all().size());
        told("aa", "code 1");
        Check.same(1, ledger.mergeInto(queue, stats, NOW));
        pass(queue, NOW + 60_000);
        Check.same(Arrays.asList("a@example.com", "b@example.com"), net.to());
    }

    public void testWhatDidNotGoOutIsSentAfterTheUnlock() throws Exception {
        net.down = new TransportException(TransportException.Kind.SESSION, "no network", null);
        early("aa", "code 1");
        pass(ledger, NOW);
        net.down = null;
        ledger.mergeInto(queue, stats, NOW);
        told("aa", "code 1");
        pass(queue, NOW + 60_000);
        Check.same(2, net.accepted.size());
    }

    public void testNoTextIsEverWritten() throws Exception {
        net.down = new TransportException(TransportException.Kind.SESSION, "no network", null);
        early("aa", "code 1");
        Check.that(!files().contains("code 1"), "no text while it waits");
        pass(ledger, NOW);
        Check.that(!files().contains("code 1"), "nor after a failure");
        Check.that(!new String(Files.readAllBytes(new File(dir, "early/aa.msg").toPath()),
                StandardCharsets.UTF_8).contains("example.com"), "and the rest is sealed");
        // The process ended: until its text is read again, it is not sent as an empty mail.
        ledger = new Ledger(new File(dir, "early"), seal);
        net.down = null;
        pass(ledger, NOW + 60_000);
        Check.same(0, net.accepted.size());
        ledger.text("aa", "code 1");
        pass(ledger, NOW + 3_600_000);
        Check.has(net.accepted.get(0).body, "code 1");
    }

    public void testTheCopyHasOnlyWhatSendingNeeds() throws Exception {
        Arrivals.follow(stats, List.of(), config.rules, 0, NOW - 5000);
        queue.add(QueueTest.item("aa", NOW, "a@example.com"));
        String text = Copy.text(config, stats, Ledger.known(queue, NOW));
        Check.same(text, Copy.text(config, stats, Ledger.known(queue, NOW)));
        Check.that(!text.contains("other@"), "the addresses on offer stay out");
        Check.that(!text.contains(QueueTest.SECRET), "no text of a message");
        Copy c = Copy.read(text);
        Check.same("secret", c.config.password);
        Check.same(config.rules.get(0).to, c.config.rules.get(0).to);
        Check.same(NOW - 5000, c.since(3));
        Check.same(0L, c.since(5));
        Check.that(c.known.contains("aa"), "what was handled before");
    }

    private static Waiting.Part part(int reference, int count, int sequence, int port, int b) {
        return new Waiting.Part(3, "+15550101", reference, count, sequence, port,
                new byte[] {(byte) b});
    }

    public void testPartsArePutTogetherInOrder() throws Exception {
        int person = 1 << 16 | 1 << 17;
        List<Waiting.Part> rows = new ArrayList<>();
        rows.add(part(7, 2, 2, person, 2));
        rows.add(part(0, 1, 1, person, 9));
        rows.add(part(8, 2, 1, person, 5));   // its other part has not come
        rows.add(part(7, 2, 1, person, 1));
        rows.add(part(0, 1, 1, 2948 | 1 << 17, 4)); // for a program, by its port
        List<List<Waiting.Part>> whole = Waiting.whole(rows);
        Check.same(2, whole.size());
        Check.same(Format.id(3, Arrays.asList(new byte[] {1}, new byte[] {2})),
                Waiting.id(3, whole.get(1)));
        Check.same("3gpp", whole.get(0).get(0).format());
        Check.same("3gpp2", part(0, 1, 1, 1 << 16 | 1 << 18, 1).format());
        Check.same("[10, -1, 0]", Arrays.toString(Waiting.bytes("0AFF00")));
    }
}
