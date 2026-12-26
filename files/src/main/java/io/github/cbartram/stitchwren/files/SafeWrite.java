// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.ReadOnlyFileSystemException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Puts bytes into a file without ever leaving half a file under its name: a temporary file is written, flushed, read
 * back and then renamed. The only other thing it deletes is the hidden {@code ._name} file that a Mac makes beside
 * the files it has just written.
 */
final class SafeWrite {
    private static final byte[] APPLE_DOUBLE = {0x00, 0x05, 0x16, 0x07};

    private final Disk disk;
    private final Path folder;
    private final String name;
    private final byte[] content;
    private final Path temporary;

    /** What was under the name before, when that could be read. */
    private byte[] before;
    private boolean replacing;

    private SafeWrite(Disk disk, Path folder, String name, byte[] content) {
        this.disk = disk;
        this.folder = folder;
        this.name = name;
        this.content = content;
        this.temporary = folder.resolve(String.format(Locale.ROOT, "stitchwren-%08x.tmp",
                ThreadLocalRandom.current().nextInt()));
    }

    /**
     * Saves into a folder, where upper and lower case count as the same name.
     *
     * @param replace whether a file that already has this name may be replaced
     */
    static SaveResult into(Disk disk, Path folder, String name, byte[] content, boolean replace) {
        try {
            Optional<String> there = find(disk, folder, name);
            if (there.isPresent()) {
                Path file = folder.resolve(there.get());
                if (disk.kind(file) != Disk.Kind.FILE) {
                    return new SaveResult.Failed("Nothing was saved. Something called " + there.get()
                            + " is there that isn't a normal file, such as a folder. Choose another name.");
                }
                if (!replace) {
                    return new SaveResult.Exists(file);
                }
            }
            SafeWrite write = new SafeWrite(disk, folder, there.orElse(name), content);
            write.replacing = there.isPresent();
            return write.run(replace);
        } catch (IOException | ReadOnlyFileSystemException e) {
            return new SaveResult.Failed("Nothing was saved. " + reason(disk, folder, e));
        }
    }

    /**
     * Saves under exactly this name, as the command line is asked to, and replaces what has it. Where upper and lower
     * case are different names, a file that differs only in them stays.
     */
    static SaveResult toExactly(Disk disk, Path folder, String name, byte[] content) {
        try {
            if (!disk.isFolder(folder)) {
                return new SaveResult.Failed("Nothing was saved. The folder " + folder + " doesn't exist.");
            }
            Disk.Kind there = disk.kind(folder.resolve(name));
            if (there != Disk.Kind.MISSING && there != Disk.Kind.FILE) {
                return new SaveResult.Failed("Nothing was saved. Something called " + name
                        + " is there that isn't a normal file, such as a folder. Choose another name.");
            }
            SafeWrite write = new SafeWrite(disk, folder, name, content);
            write.replacing = there == Disk.Kind.FILE;
            return write.run(true);
        } catch (IOException | ReadOnlyFileSystemException e) {
            return new SaveResult.Failed("Nothing was saved. " + reason(disk, folder, e));
        }
    }

    private static Optional<String> find(Disk disk, Path folder, String name) throws IOException {
        List<String> names = disk.list(folder);
        if (names.contains(name)) {
            return Optional.of(name);
        }
        return names.stream().filter(name::equalsIgnoreCase).findFirst();
    }

    private SaveResult run(boolean replace) {
        Path file = folder.resolve(name);
        try {
            disk.create(temporary);
        } catch (IOException | RuntimeException e) {
            // Nothing of ours is there, and a file that already has the temporary name isn't ours to delete.
            return new SaveResult.Failed(name + " was not saved. " + reason(disk, folder, e));
        }
        try {
            disk.write(temporary, content);
            disk.flush(temporary);
            if (!holdsContent(temporary)) {
                return notSaved("What was read back from the drive isn't what was written. "
                        + "The drive may be damaged.");
            }
            if (!replace) {
                Optional<String> appeared = find(disk, folder, name);
                if (appeared.isPresent()) {
                    cleanUp();
                    return new SaveResult.Exists(folder.resolve(appeared.get()));
                }
            }
        } catch (IOException | RuntimeException e) {
            return notSaved(reason(disk, folder, e));
        }
        if (replacing) {
            try {
                before = disk.read(file, (int) DesignFiles.MAX_FILE_SIZE);
            } catch (IOException | RuntimeException e) {
                // Without it, a failed rename can't tell whether the old file is as it was.
                System.getLogger(SafeWrite.class.getName())
                        .log(System.Logger.Level.DEBUG, "Couldn't read " + file, e);
            }
        }
        try {
            disk.rename(temporary, file);
        } catch (IOException | RuntimeException e) {
            return afterFailedRename(file, reason(disk, folder, e));
        }
        return confirm(file);
    }

    /** Nothing has been renamed yet, so whatever had the name before is as it was. */
    private SaveResult notSaved(String why) {
        return new SaveResult.Failed(name + " was not saved. " + why + " " + cleanUp());
    }

    /** Takes the temporary file away again, and says what it can about what is left. */
    private String cleanUp() {
        try {
            disk.delete(temporary);
            if (disk.isFolder(folder) && disk.kind(temporary) == Disk.Kind.MISSING) {
                removeCompanion(temporary);
                return "No unfinished file was left behind.";
            }
        } catch (IOException | RuntimeException e) {
            System.getLogger(SafeWrite.class.getName())
                    .log(System.Logger.Level.WARNING, "Couldn't remove " + temporary, e);
        }
        return "An unfinished file called " + temporary.getFileName()
                + " may still be there. It is safe to delete it.";
    }

    /** The temporary file is only deleted when what was under the name before is known to be as it was. */
    private SaveResult afterFailedRename(Path file, String why) {
        try {
            if (disk.isFolder(folder)) {
                boolean unfinished = disk.kind(temporary) != Disk.Kind.MISSING;
                Disk.Kind there = disk.kind(file);
                if (there == Disk.Kind.FILE && holdsContent(file)) {
                    if (unfinished) {
                        cleanUp();
                    }
                    return confirm(file);
                }
                String failed = name + " was not saved. " + why + " ";
                boolean asBefore = replacing
                        ? there == Disk.Kind.FILE && before != null
                                && Arrays.equals(disk.read(file, before.length + 1), before)
                        : there == Disk.Kind.MISSING;
                String now = there == Disk.Kind.MISSING
                        ? "There is no file called " + name + " there now."
                        : "Check the file called " + name + " there before you use it.";
                if (asBefore) {
                    String old = replacing ? "The file that was there is unchanged." : now;
                    return new SaveResult.Failed(failed + old + " " + cleanUp());
                }
                if (unfinished && holdsContent(temporary)) {
                    // This may be the only complete copy on the drive.
                    return new SaveResult.Failed(failed + now + " The new design is there under the name "
                            + temporary.getFileName() + ". Save again before you take the drive away.");
                }
                return new SaveResult.Failed(failed + now + " " + cleanUp());
            }
        } catch (IOException | RuntimeException e) {
            System.getLogger(SafeWrite.class.getName())
                    .log(System.Logger.Level.WARNING, "Couldn't look at " + file, e);
        }
        return new SaveResult.Failed("Stitchwren can't tell whether " + name + " was saved. " + why
                + " Don't sew from it. Connect the drive again and save once more. A file called "
                + temporary.getFileName() + " may be there too, and it is safe to delete it.");
    }

    /** Reads the file under its final name. Only when it is the same is it saved. */
    private SaveResult confirm(Path file) {
        List<String> notes = new ArrayList<>();
        try {
            disk.flushFolder(folder);
        } catch (IOException | RuntimeException e) {
            // Windows can't open a folder for this. Reading the file back still has to work.
            System.getLogger(SafeWrite.class.getName())
                    .log(System.Logger.Level.DEBUG, "Couldn't flush " + folder, e);
        }
        try {
            if (!holdsContent(file)) {
                return remove(file);
            }
        } catch (IOException | RuntimeException e) {
            return new SaveResult.Failed(name + " was written, but it couldn't be read back. "
                    + reason(disk, folder, e) + " Don't sew from it. Save it again.");
        }
        for (Path written : List.of(file, temporary)) {
            try {
                removeCompanion(written);
            } catch (IOException | RuntimeException e) {
                notes.add("A hidden file called ._" + written.getFileName()
                        + " couldn't be removed. If the machine shows it as a design, don't pick it.");
            }
        }
        return new SaveResult.Saved(file, notes);
    }

    private SaveResult remove(Path file) {
        String problem = name + " was not saved. What was read back from the drive isn't what was written. ";
        try {
            disk.delete(file);
            if (disk.isFolder(folder) && disk.kind(file) == Disk.Kind.MISSING) {
                return new SaveResult.Failed(problem + "The damaged file was deleted.");
            }
        } catch (IOException | RuntimeException e) {
            System.getLogger(SafeWrite.class.getName())
                    .log(System.Logger.Level.WARNING, "Couldn't remove " + file, e);
        }
        return new SaveResult.Failed(problem + "A damaged file called " + name + " may be there. Don't sew it.");
    }

    private boolean holdsContent(Path file) throws IOException {
        return Arrays.equals(disk.read(file, content.length + 1), content);
    }

    /** Deletes the {@code ._} file beside a file that was just written, if it is what a Mac puts there. */
    private void removeCompanion(Path written) throws IOException {
        Path companion = written.resolveSibling("._" + written.getFileName());
        if (disk.kind(companion) == Disk.Kind.FILE
                && Arrays.equals(disk.read(companion, APPLE_DOUBLE.length), APPLE_DOUBLE)) {
            disk.delete(companion);
        }
    }

    private static String reason(Disk disk, Path folder, Exception e) {
        System.getLogger(SafeWrite.class.getName())
                .log(System.Logger.Level.WARNING, "Saving to " + folder + " failed", e);
        try {
            if (!disk.isFolder(folder)) {
                return "The drive or folder can't be reached anymore. It may have been pulled out.";
            }
        } catch (IOException | RuntimeException gone) {
            return "The drive or folder doesn't answer. It may have been pulled out.";
        }
        String detail = e instanceof FileSystemException failure && failure.getReason() != null
                ? failure.getReason()
                : String.valueOf(e.getMessage());
        String lower = detail.toLowerCase(Locale.ROOT);
        if (lower.contains("no space") || lower.contains("not enough space") || lower.contains("disk is full")
                || lower.contains("disk full")) {
            return "There isn't enough room on the drive.";
        }
        if (e instanceof ReadOnlyFileSystemException || lower.contains("read-only")
                || lower.contains("write protected")) {
            return "The drive can only be read. It may be locked against writing.";
        }
        if (e instanceof AccessDeniedException || lower.contains("not permitted")
                || lower.contains("access is denied") || lower.contains("permission denied")) {
            return "The computer didn't allow writing there.";
        }
        if (e instanceof NoSuchFileException) {
            return "A file disappeared while it was being saved.";
        }
        return "The system said: " + detail + ".";
    }
}
