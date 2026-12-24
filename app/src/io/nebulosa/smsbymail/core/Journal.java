package io.nebulosa.smsbymail.core;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.TimeZone;

/**
 * What the app did, line by line, for whoever has to find out why it does not work on a phone out
 * of reach. In English and never with the text of a message, its sender or a password.
 */
public final class Journal {
    static final int MAX_BYTES = 64 * 1024;

    private final File file;

    public Journal(File file) {
        this.file = file;
    }

    public synchronized void add(String what, long now, TimeZone zone) throws IOException {
        if (file.length() > MAX_BYTES) {
            List<String> lines = lines(Integer.MAX_VALUE);
            Disk.write(file, (String.join("\n", lines.subList(lines.size() / 2, lines.size()))
                    + "\n").getBytes(StandardCharsets.UTF_8));
        }
        try (FileOutputStream out = new FileOutputStream(file, true)) {
            out.write((Format.date("MM-dd HH:mm:ss", now, zone) + " "
                    + what.replaceAll("\\p{Cntrl}+", " ") + "\n")
                    .getBytes(StandardCharsets.UTF_8));
        }
    }

    /** The last lines, oldest first. */
    public synchronized List<String> lines(int last) throws IOException {
        if (!file.exists()) {
            return List.of();
        }
        // Not readAllLines: a write cut short by a dead battery may leave broken UTF-8.
        List<String> all = List.of(new String(Files.readAllBytes(file.toPath()),
                StandardCharsets.UTF_8).split("\n"));
        return all.subList(Math.max(0, all.size() - last), all.size());
    }
}
