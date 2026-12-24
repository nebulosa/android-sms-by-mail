package io.nebulosa.smsbymail.core;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/** Writes a file so that a crash or a dead battery leaves the old one or the new one, whole. */
public final class Disk {
    private Disk() {}

    public static void write(File target, byte[] content) throws IOException {
        String name = target.getName();
        int dot = name.lastIndexOf('.');
        File tmp = new File(target.getParentFile(),
                (dot < 0 ? name : name.substring(0, dot)) + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(content);
            out.getFD().sync();
        }
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
        // The new name is safe only once the folder itself is on disk.
        try (FileChannel dir = FileChannel.open(target.getParentFile().toPath(),
                StandardOpenOption.READ)) {
            dir.force(true);
        }
    }
}
