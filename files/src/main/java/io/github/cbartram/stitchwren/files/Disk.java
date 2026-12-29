// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

/**
 * What saving a design asks of a drive, one step at a time, so that each step can be made to fail.
 */
public interface Disk {
    /** What is at a path. A link counts as {@link #OTHER}. */
    enum Kind {
        MISSING, FILE, FOLDER, OTHER
    }

    /** @throws IOException also when it can't be told, such as when the drive doesn't answer */
    Kind kind(Path path) throws IOException;

    /**
     * Whether a folder can be reached at this path. Unlike {@link #kind}, a link to a folder counts, since a person can
     * choose one to save into.
     */
    boolean isFolder(Path path) throws IOException;

    /** The names in a folder. */
    List<String> list(Path folder) throws IOException;

    /** Makes a new, empty file, and fails when there is one already. */
    void create(Path file) throws IOException;

    void write(Path file, byte[] content) throws IOException;

    /** Has the system put the file on the drive, and not only in memory. */
    void flush(Path file) throws IOException;

    /** Has the system put the folder's list of names on the drive. Not every system can. */
    void flushFolder(Path folder) throws IOException;

    /** At most the first {@code limit} bytes of a file. */
    byte[] read(Path file, int limit) throws IOException;

    /** Gives a file its new name, in one step where the drive can, and replaces what has that name. */
    void rename(Path from, Path to) throws IOException;

    /**
     * Gives a file a name that nothing has. Nothing is ever replaced: where the system can't do that in one step, the
     * look for a file and the move are two, as {@code docs/project-format.md} says.
     *
     * @throws java.nio.file.FileAlreadyExistsException when the name is taken
     */
    default void moveNew(Path from, Path to) throws IOException {
        if (kind(to) != Kind.MISSING) {
            throw new FileAlreadyExistsException(to.toString());
        }
        rename(from, to);
    }

    /** Deletes a file. Nothing happens when there is none. */
    void delete(Path file) throws IOException;

    /** Whether a file isn't marked read only. */
    default boolean writable(Path file) {
        return Files.isWritable(file);
    }

    /** Waits a moment before something is tried again. */
    default void pause(long millis) throws IOException {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Saving was interrupted");
        }
    }

    /** When a file was last written. */
    default Instant modified(Path file) throws IOException {
        return Files.getLastModifiedTime(file, LinkOption.NOFOLLOW_LINKS).toInstant();
    }

    /** The drives and folders of this computer. */
    static Disk system() {
        return new Disk() {
            @Override
            public Kind kind(Path path) throws IOException {
                try {
                    BasicFileAttributes found =
                            Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    if (found.isRegularFile()) {
                        return Kind.FILE;
                    }
                    return found.isDirectory() ? Kind.FOLDER : Kind.OTHER;
                } catch (NoSuchFileException e) {
                    return Kind.MISSING;
                }
            }

            @Override
            public boolean isFolder(Path path) throws IOException {
                try {
                    return Files.readAttributes(path, BasicFileAttributes.class).isDirectory();
                } catch (NoSuchFileException e) {
                    return false;
                }
            }

            @Override
            public List<String> list(Path folder) throws IOException {
                try (Stream<Path> entries = Files.list(folder)) {
                    return entries.map(entry -> entry.getFileName().toString()).toList();
                } catch (java.io.UncheckedIOException e) {
                    throw e.getCause();
                }
            }

            @Override
            public void create(Path file) throws IOException {
                Files.createFile(file);
            }

            @Override
            public void write(Path file, byte[] content) throws IOException {
                try (FileChannel out = FileChannel.open(file, StandardOpenOption.WRITE,
                        StandardOpenOption.TRUNCATE_EXISTING)) {
                    ByteBuffer rest = ByteBuffer.wrap(content);
                    while (rest.hasRemaining()) {
                        out.write(rest);
                    }
                }
            }

            @Override
            public void flush(Path file) throws IOException {
                try (FileChannel out = FileChannel.open(file, StandardOpenOption.WRITE)) {
                    out.force(true);
                }
            }

            @Override
            public void flushFolder(Path folder) throws IOException {
                try (FileChannel channel = FileChannel.open(folder, StandardOpenOption.READ)) {
                    channel.force(true);
                }
            }

            @Override
            public byte[] read(Path file, int limit) throws IOException {
                try (InputStream in = Files.newInputStream(file)) {
                    return in.readNBytes(limit);
                }
            }

            @Override
            public void rename(Path from, Path to) throws IOException {
                try {
                    Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
                }
            }

            @Override
            public void moveNew(Path from, Path to) throws IOException {
                // Without options Java never replaces, and on Windows the system makes sure of it in one step.
                Files.move(from, to);
            }

            @Override
            public void delete(Path file) throws IOException {
                Files.deleteIfExists(file);
            }
        };
    }
}
