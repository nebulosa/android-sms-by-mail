package io.nebulosa.smsbymail.core;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

public final class QueueTest {
    static final String SECRET = "code 482913";

    static Item item(String id, long at, String... to) {
        return Item.routed(id, at, 3, "One", "+1555", SECRET, Arrays.asList(to));
    }

    static String everythingOnDisk(File dir) throws Exception {
        StringBuilder all = new StringBuilder();
        for (File f : dir.listFiles()) {
            all.append(new String(Files.readAllBytes(f.toPath()), "UTF-8"));
        }
        return all.toString();
    }

    public void testSurvivesANewProcess() throws Exception {
        File dir = AllTests.folder();
        Item in = Item.routed("aa", 5, 3, "O=ne", "+1555", "\u00f1 \ud83d\ude00\n#x=\\ \ud83d",
                Arrays.asList("a@example.com", "b@example.com"));
        Check.that(new Queue(dir).add(in), "added");
        Item out = new Queue(dir).pending().get(0);
        Check.same(in.body, out.body);
        Check.same("O=ne", out.simLabel);
        Check.same("+1555", out.sender);
        Check.same(5L, out.receivedAt);
        Check.same(3, out.subId);
        Check.same("b@example.com", out.deliveries.get(1).to);
    }

    public void testTheSameMessageTwiceIsOne() throws Exception {
        File dir = AllTests.folder();
        Queue q = new Queue(dir);
        Check.that(q.add(item("aa", 5, "a@example.com")), "first");
        Check.that(!q.add(item("aa", 9, "a@example.com")), "second");
        Check.same(1, q.pending().size());
        // Also once it was sent, and in another process.
        Item i = q.pending().get(0);
        i.deliveries.get(0).sentAt = 10;
        q.update(i);
        Check.that(!new Queue(dir).add(item("aa", 11, "a@example.com")), "after the send");
        Check.same(0, new Queue(dir).pending().size());
    }

    public void testTheBodyIsErasedOnceEveryAddressHasIt() throws Exception {
        File dir = AllTests.folder();
        Queue q = new Queue(dir);
        q.add(item("aa", 5, "a@example.com", "b@example.com"));
        Item i = q.pending().get(0);
        i.deliveries.get(0).sentAt = 10;
        q.update(i);
        Check.same(SECRET, q.pending().get(0).body);
        i.deliveries.get(1).sentAt = 11;
        q.update(i);
        Check.hasNot(everythingOnDisk(dir), "482913");
        Check.same("+1555", q.all().get(0).sender);
    }

    public void testAHalfWrittenFileIsNoMessage() throws Exception {
        File dir = AllTests.folder();
        Files.write(new File(dir, "aa.tmp").toPath(), new byte[] {1, 2});
        Queue q = new Queue(dir);
        Check.same(0, q.all().size());
        Check.that(q.add(item("aa", 5, "a@example.com")), "its redelivery is taken");
    }

    public void testADamagedFileIsKeptAndCounted() throws Exception {
        File dir = AllTests.folder();
        Queue q = new Queue(dir);
        q.add(item("aa", 5, "a@example.com"));
        Files.write(new File(dir, "bb.msg").toPath(), "state=what\n".getBytes("UTF-8"));
        Check.same(1, q.all().size());
        Check.same(1, q.damaged());
        Check.that(new File(dir, "bb.bad").exists(), "set aside, not deleted");
        Check.same(1, new Queue(dir).damaged());
    }

    public void testOldestFirst() throws Exception {
        Queue q = new Queue(AllTests.folder());
        q.add(item("aa", 9, "a@example.com"));
        q.add(item("bb", 5, "a@example.com"));
        Check.same("bb", q.pending().get(0).id);
    }

    public void testPruneForgetsOnlyOldFinishedOnes() throws Exception {
        Queue q = new Queue(AllTests.folder());
        q.add(item("aa", 1, "a@example.com"));
        q.add(item("bb", 1, "a@example.com"));
        Item i = q.pending().get(0);
        i.deliveries.get(0).sentAt = 2;
        q.update(i);
        q.prune(Queue.KEEP_MS);
        Check.same(2, q.all().size());
        q.prune(Queue.KEEP_MS + 3);
        Check.same(1, q.all().size());
        Check.same("bb", q.all().get(0).id);
    }

    public void testIdsThatAreNoFileNameAreRefused() throws Exception {
        Queue q = new Queue(AllTests.folder());
        Check.fails(IllegalArgumentException.class,
                () -> q.add(item("../x", 1, "a@example.com")));
    }
}
