package io.nebulosa.smsbymail.core;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The messages on disk, one file each, named by the message's identity. A finished message keeps
 * its file without the text: that one file is the history shown on the screen and what makes a
 * repeated announcement of the same message harmless.
 */
public class Queue {
    /** How long a finished message is remembered. */
    static final long KEEP_MS = 7L * 24 * 60 * 60 * 1000;

    private final File dir;

    public Queue(File dir) throws IOException {
        this.dir = dir;
        Files.createDirectories(dir.toPath());
    }

    /** Stores a new message; false when it was already here. On return it is safely on disk. */
    public synchronized boolean add(Item item) throws IOException {
        if (file(item).exists()) {
            return false;
        }
        update(item);
        return true;
    }

    public synchronized void update(Item item) throws IOException {
        item.settle();
        Disk.write(file(item), pack(item));
    }

    byte[] pack(Item item) throws IOException {
        return item.toBytes();
    }

    Item unpack(String id, byte[] bytes) throws IOException {
        return Item.fromBytes(id, bytes);
    }

    final synchronized void forget(Item item) throws IOException {
        Files.deleteIfExists(file(item).toPath());
    }

    private File file(Item item) {
        if (!item.id.matches("[A-Za-z0-9-]+")) {
            throw new IllegalArgumentException("not an id: " + item.id);
        }
        return new File(dir, item.id + ".msg");
    }

    /** Every message, oldest first. A file that cannot be understood is set aside, not deleted. */
    public synchronized List<Item> all() throws IOException {
        List<Item> items = new ArrayList<>();
        for (File f : files(".msg")) {
            String name = f.getName();
            byte[] bytes = Files.readAllBytes(f.toPath());
            try {
                items.add(unpack(name.substring(0, name.length() - 4), bytes));
            } catch (IllegalArgumentException e) {
                // Counted by damaged(), which the screen reports.
                Files.move(f.toPath(),
                        new File(dir, name.substring(0, name.length() - 4) + ".bad").toPath());
            }
        }
        items.sort(Comparator.comparingLong((Item i) -> i.receivedAt).thenComparing(i -> i.id));
        return items;
    }

    public List<Item> pending() throws IOException {
        List<Item> items = all();
        items.removeIf(Item::isDone);
        return items;
    }

    public int damaged() throws IOException {
        return files(".bad").size();
    }

    /** Forgets finished messages older than {@link #KEEP_MS}, and the prints of texts sooner. */
    public synchronized void prune(long now) throws IOException {
        for (Item i : all()) {
            if (i.isDone() && now - i.receivedAt > KEEP_MS) {
                Files.delete(file(i).toPath());
            } else if (i.isDone() && !i.print.isEmpty() && now - i.receivedAt > Item.COPY_MS) {
                i.print = "";
                update(i);
            }
        }
    }

    private List<File> files(String suffix) throws IOException {
        File[] found = dir.listFiles((d, name) -> name.endsWith(suffix));
        if (found == null) {
            throw new IOException("cannot list the queue");
        }
        return List.of(found);
    }
}
