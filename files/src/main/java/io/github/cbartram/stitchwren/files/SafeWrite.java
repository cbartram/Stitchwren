// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.ReadOnlyFileSystemException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

/**
 * Puts bytes into a file without ever leaving half a file under its name: a temporary file is written, flushed, read
 * back and then renamed, and the file is read back under its name. When what is there then isn't what was written,
 * nothing guesses whose it is: it is kept, and the file from before is written from memory beside it.
 *
 * <p>A caller that couldn't read the last save back says what it wrote. When exactly that is under the name now, that
 * save was fine after all.
 *
 * <p>What it deletes: its own temporary files, among them the draft of a copy that couldn't be written whole, old temporary files that killed
 * saves left behind, and the hidden {@code ._name} file that a Mac makes beside the files it has just written. The
 * steps and what isn't guaranteed are in {@code docs/project-format.md}.
 */
final class SafeWrite {
    private static final byte[] APPLE_DOUBLE = {0x00, 0x05, 0x16, 0x07};
    /** The waits before a file that can't be read right after the rename is read again. */
    private static final long[] WAITS_MILLIS = {50, 100, 200, 400, 800};
    private static final Pattern TEMPORARY = Pattern.compile("stitchwren-[0-9a-f]{8}\\.tmp");
    /** No save runs for this long, so an older temporary file is what a killed save left. */
    private static final Duration LEFTOVER_AGE = Duration.ofDays(7);
    private static final int MOST_NAMES = 100;

    /** Whether the person agreed to replace what is under the name. */
    @FunctionalInterface
    interface Agreement {
        Agreement ANY = there -> Optional.empty();

        /**
         * @param there what is under the name, or null when there is nothing
         * @return why it must stay as it is, or nothing
         */
        Optional<SaveResult> refusal(byte[] there) throws IOException;
    }

    private final Disk disk;
    private final Path folder;
    private final String name;
    private final byte[] content;
    private final Path temporary;
    /** The digest of what the last save to this name wrote without reading it back, or null. */
    private final String lastWritten;
    /** Whether what was under the name when the save started is that. */
    private boolean lastWasFine;
    /** What was under the name when the save started, or null when there was nothing. */
    private byte[] before;

    private SafeWrite(Disk disk, Path folder, String name, byte[] content, String lastWritten) {
        this.disk = disk;
        this.folder = folder;
        this.name = name;
        this.content = content;
        this.lastWritten = lastWritten;
        this.temporary = folder.resolve(String.format(Locale.ROOT, "stitchwren-%08x.tmp",
                ThreadLocalRandom.current().nextInt()));
    }

    /**
     * Saves into a folder, where upper and lower case count as the same name.
     *
     * @param replace whether a file that already has this name may be replaced
     */
    static SaveResult into(Disk disk, Path folder, String name, byte[] content, boolean replace, Agreement agreed) {
        return into(disk, folder, name, content, replace, agreed, null);
    }

    /** As above, with the {@link #lastWritten} digest. */
    static SaveResult into(Disk disk, Path folder, String name, byte[] content, boolean replace, Agreement agreed,
                           String lastWritten) {
        try {
            Optional<String> there = find(disk, folder, name);
            if (there.isPresent()) {
                Path file = folder.resolve(there.get());
                if (disk.kind(file) != Disk.Kind.FILE) {
                    return notAFile(there.get());
                }
                if (!replace) {
                    return new SaveResult.Exists(file);
                }
            }
            SafeWrite write = new SafeWrite(disk, folder, there.orElse(name), content, lastWritten);
            // A file that turns up after the list was looked at was never agreed to either.
            Agreement none = found -> found == null ? Optional.empty()
                    : Optional.of(new SaveResult.Changed(folder.resolve(write.name)));
            return write.run(replace ? agreed : none);
        } catch (IOException | ReadOnlyFileSystemException e) {
            return new SaveResult.Failed("Nothing was saved. " + reason(disk, folder, e));
        }
    }

    /**
     * Saves under exactly this name, as the command line is asked to, and replaces what has it. Where upper and lower
     * case are different names, a file that differs only in them stays.
     */
    static SaveResult toExactly(Disk disk, Path folder, String name, byte[] content, Agreement agreed) {
        return toExactly(disk, folder, name, content, agreed, null);
    }

    /** As above, with the {@link #lastWritten} digest. */
    static SaveResult toExactly(Disk disk, Path folder, String name, byte[] content, Agreement agreed,
                                String lastWritten) {
        try {
            if (!disk.isFolder(folder)) {
                return new SaveResult.Failed("Nothing was saved. The folder " + folder + " doesn't exist.");
            }
            Disk.Kind there = disk.kind(folder.resolve(name));
            if (there != Disk.Kind.MISSING && there != Disk.Kind.FILE) {
                return notAFile(name);
            }
            return new SafeWrite(disk, folder, name, content, lastWritten).run(agreed);
        } catch (IOException | ReadOnlyFileSystemException e) {
            return new SaveResult.Failed("Nothing was saved. " + reason(disk, folder, e));
        }
    }

    private static SaveResult notAFile(String name) {
        return new SaveResult.Failed("Nothing was saved. Something called " + name
                + " is there that isn't a normal file, such as a folder. Choose another name.");
    }

    private static Optional<String> find(Disk disk, Path folder, String name) throws IOException {
        List<String> names = disk.list(folder);
        if (names.contains(name)) {
            return Optional.of(name);
        }
        return names.stream().filter(name::equalsIgnoreCase).findFirst();
    }

    private SaveResult run(Agreement agreed) {
        Path file = folder.resolve(name);
        try {
            before = look(file);
            Optional<SaveResult> refusal = agreed.refusal(before);
            if (refusal.isPresent()) {
                return refusal.get();
            }
        } catch (IOException | RuntimeException e) {
            return new SaveResult.Failed(name + " was not saved. Stitchwren couldn't look at what is under that "
                    + "name, so nothing was changed. " + reason(disk, folder, e));
        }
        if (before != null && before.length > DesignFiles.MAX_FILE_SIZE) {
            return new SaveResult.Failed(name + " was not saved. The file that is there is too large to be kept "
                    + "safe while it is replaced. Save under another name.");
        }
        lastWasFine = lastWritten != null && before != null && lastWritten.equals(ProjectFiles.digest(before));
        if (lastWasFine && Arrays.equals(before, content)) {
            return saved(file, "");
        }
        try {
            disk.create(temporary);
        } catch (IOException | RuntimeException e) {
            // Nothing of ours is there, and a file that already has the temporary name isn't ours to delete.
            return new SaveResult.Failed(name + " was not saved. " + reason(disk, folder, e));
        }
        try {
            disk.write(temporary, content);
            disk.flush(temporary);
            if (!holds(temporary, content)) {
                return notSaved("What was read back from the drive isn't what was written. "
                        + "The drive may be damaged.");
            }
            if (!Arrays.equals(look(file), before)) {
                String left = leftover();
                return left.isEmpty() ? new SaveResult.Changed(file)
                        : new SaveResult.Failed(name + " was not saved. It changed while it was being saved." + left);
            }
        } catch (IOException | RuntimeException e) {
            return notSaved(reason(disk, folder, e));
        }
        try {
            disk.rename(temporary, file);
        } catch (IOException | RuntimeException e) {
            return afterFailedRename(file, reason(disk, folder, e));
        }
        return confirm(file, "");
    }

    /** The bytes of a file, or null when there is none. A drive that is gone is not the same as no file. */
    private byte[] look(Path file) throws IOException {
        if (disk.kind(file) == Disk.Kind.MISSING) {
            if (!disk.isFolder(folder)) {
                throw new IOException("The folder can't be reached");
            }
            return null;
        }
        return disk.read(file, (int) DesignFiles.MAX_FILE_SIZE + 1);
    }

    /** As {@link #look}, and tries again for a moment, since virus scanners and cloud programs hold new files. */
    private byte[] lookPatiently(Path file) throws IOException {
        for (int attempt = 0; ; attempt++) {
            try {
                return look(file);
            } catch (IOException e) {
                if (attempt == WAITS_MILLIS.length || !disk.isFolder(folder)) {
                    throw e;
                }
                disk.pause(WAITS_MILLIS[attempt]);
            }
        }
    }

    /** Nothing has been renamed yet, so this save didn't touch what has the name. */
    private SaveResult notSaved(String why) {
        return new SaveResult.Failed(name + " was not saved. " + why + " " + cleanUp());
    }

    /** Takes the temporary file away again, and says what it can about what is left. */
    private String cleanUp() {
        String left = leftover();
        return left.isEmpty() ? "No unfinished file was left behind." : left.strip();
    }

    /** Takes the temporary file away, and names it only when it may still be there. */
    private String leftover() {
        return remove(temporary) ? "" : " An unfinished file called " + temporary.getFileName()
                + " may still be there. It is safe to delete it.";
    }

    /** @return whether the file is known to be gone */
    private boolean remove(Path file) {
        try {
            disk.delete(file);
            if (disk.isFolder(folder) && disk.kind(file) == Disk.Kind.MISSING) {
                removeCompanion(file);
                return true;
            }
        } catch (IOException | RuntimeException e) {
            log(System.Logger.Level.WARNING, "Couldn't remove " + file, e);
        }
        return false;
    }

    private SaveResult afterFailedRename(Path file, String why) {
        byte[] found;
        try {
            found = lookPatiently(file);
        } catch (IOException | RuntimeException e) {
            log(System.Logger.Level.WARNING, "Couldn't look at " + file, e);
            String left = leftover();
            return unconfirmed(file, "Stitchwren can't tell whether " + name + " was saved. " + why + left,
                    keepBefore());
        }
        if (Arrays.equals(found, content)) {
            return confirm(file, leftover());
        }
        if (Arrays.equals(found, before)) {
            return notSaved(why + (before == null ? " There is no file of that name there."
                    : " The file that was there is as it was."));
        }
        return notWhatWasSaved(file, found, why + leftover());
    }

    /**
     * Reads the file under its final name. Only when it is the same is it saved.
     *
     * @param left what to say about an unfinished file that may still be there, or nothing
     */
    private SaveResult confirm(Path file, String left) {
        try {
            disk.flushFolder(folder);
        } catch (IOException | RuntimeException e) {
            // Windows can't open a folder for this. Reading the file back still has to work.
            log(System.Logger.Level.DEBUG, "Couldn't flush " + folder, e);
        }
        byte[] found;
        try {
            found = lookPatiently(file);
        } catch (IOException | RuntimeException e) {
            // A file that is held can't be told from a whole one. What the last save wrote is not copied again.
            return unconfirmed(file, name + " was written, but it couldn't be read back. " + reason(disk, folder, e) + left,
                    lastWasFine ? " No copy of the file from before was made, since it held what your last save wrote."
                            : keepBefore());
        }
        if (!Arrays.equals(found, content)) {
            return notWhatWasSaved(file, found, "What is there now isn't what was written. Another program may have "
                    + "changed it, or the drive is damaged." + left);
        }
        return saved(file, left);
    }

    private SaveResult saved(Path file, String left) {
        List<String> notes = new ArrayList<>();
        if (!left.isEmpty()) {
            notes.add(left.strip());
        }
        for (Path written : List.of(file, temporary)) {
            try {
                removeCompanion(written);
            } catch (IOException | RuntimeException e) {
                log(System.Logger.Level.WARNING, "Couldn't remove the hidden file beside " + written, e);
                if (isThere(companion(written))) {
                    notes.add("A hidden file called " + companion(written).getFileName()
                            + " couldn't be removed. If the machine shows it as a design, don't pick it.");
                }
            }
        }
        removeLeftovers();
        return new SaveResult.Saved(file, notes);
    }

    /** Nobody knows what is under the name. */
    private SaveResult unconfirmed(Path file, String start, String old) {
        return new SaveResult.Unconfirmed(file, start + doNotSew() + old + " Save again in a moment.");
    }

    /**
     * What is under the name isn't what was saved. Nothing of it is deleted: a whole project stays and ours goes
     * beside it, and everything else is moved to a name that no machine shows as a design.
     *
     * @param found what is under the name, or null when there is nothing
     */
    private SaveResult notWhatWasSaved(Path file, byte[] found, String why) {
        StringBuilder message = new StringBuilder(name).append(" was not saved. ").append(why);
        boolean project = ProjectFiles.isProject(name);
        if (found == null) {
            message.append(" There is no file called ").append(name).append(" there now.");
        } else if (project && ProjectFiles.isWhole(found)) {
            int dot = name.lastIndexOf('.');
            message.append(" A different, whole project is under that name, and it was left there. ")
                    .append(keep(content, name.substring(0, dot) + "-mine", name.substring(dot),
                            "Yours is beside it as ", "Yours was written beside it as ",
                            "Stitchwren couldn't write yours beside it. It is still open."));
        } else {
            message.append(' ').append(moveAside(file, found));
        }
        if (found != null && before != null && Arrays.equals(found, before)) {
            message.append(" That is the file that was there before.");
        } else {
            message.append(keepBefore());
        }
        return new SaveResult.Unconfirmed(file, message.append(doNotSew()).toString());
    }

    /** Moves what is under the name to a free name, and says where it is now. */
    private String moveAside(Path file, byte[] found) {
        String lies = "Stitchwren couldn't move aside what lies there, so look at " + name
                + " and at files ending in .unchecked.";
        Optional<Move> move = moveToFree(file, name, ".unchecked");
        if (move.isEmpty()) {
            return lies;
        }
        Path target = move.get().to();
        String moved = "What lay under that name is now called " + target.getFileName() + ".";
        if (move.get().done()) {
            return moved;
        }
        // Whatever is at the target now stays, since nothing shows that this save put it there.
        try {
            if (disk.kind(file) == Disk.Kind.MISSING && disk.kind(target) == Disk.Kind.FILE && holds(target, found)) {
                return moved;
            }
            if (disk.isFolder(folder) && disk.kind(target) == Disk.Kind.MISSING) {
                return lies;
            }
        } catch (IOException | RuntimeException e) {
            log(System.Logger.Level.DEBUG, "Couldn't look at " + target, e);
        }
        return lies + " A file called " + target.getFileName() + " may be there, and it may not be whole.";
    }

    /** A move to a free name, and whether the drive said that it happened. */
    private record Move(Path to, boolean done) {
    }

    /** Moves a file to the first of these names that nothing has, without ever replacing a file. */
    private Optional<Move> moveToFree(Path from, String stem, String ending) {
        for (int number = 1; number <= MOST_NAMES; number++) {
            Path to = folder.resolve(stem + (number == 1 ? "" : "-" + number) + ending);
            try {
                disk.moveNew(from, to);
                return Optional.of(new Move(to, true));
            } catch (FileAlreadyExistsException e) {
                log(System.Logger.Level.DEBUG, to + " is taken", e);
            } catch (IOException | RuntimeException e) {
                log(System.Logger.Level.WARNING, "Couldn't move " + from + " to " + to, e);
                return Optional.of(new Move(to, false));
            }
        }
        return Optional.empty();
    }

    /**
     * Writes the file from before out of memory, if there was one, and says what became of it. A copy that an earlier
     * save kept of the very same bytes is named instead of writing another.
     */
    private String keepBefore() {
        if (before == null) {
            return "";
        }
        String kept = " The file that was there before is kept as ";
        Pattern copies = Pattern.compile(Pattern.quote(name) + "(-\\d+)?\\.before");
        try {
            for (String entry : disk.list(folder)) {
                if (copies.matcher(entry).matches() && holds(folder.resolve(entry), before)) {
                    return kept + entry + ".";
                }
            }
        } catch (IOException | RuntimeException e) {
            log(System.Logger.Level.DEBUG, "Couldn't look for earlier copies in " + folder, e);
        }
        return keep(before, name, ".before", kept, " A copy of the file that was there before was written as ",
                " Stitchwren couldn't keep a whole copy of the file that was there before.");
    }

    /**
     * Writes bytes under a free name. They are written under a name of this save first and then moved there without
     * replacing anything, so that nothing is ever written into a name that another program may use.
     *
     * @param kept      what to say in front of the name of a copy that was read back
     * @param unchecked what to say in front of the name of a copy that was written and can't be read yet
     * @param failed    what to say when there is none
     */
    private String keep(byte[] bytes, String stem, String ending, String kept, String unchecked, String failed) {
        Path draft = folder.resolve(temporary.getFileName().toString().replace("stitchwren-",
                String.format(Locale.ROOT, "stitchwren-copy-%04x-", ThreadLocalRandom.current().nextInt(0x10000))));
        try {
            disk.create(draft);
        } catch (IOException | RuntimeException e) {
            log(System.Logger.Level.WARNING, "Couldn't make " + draft, e);
            return failed;
        }
        boolean whole;
        try {
            disk.write(draft, bytes);
            disk.flush(draft);
            whole = !Boolean.FALSE.equals(reads(draft, bytes));
        } catch (IOException | RuntimeException e) {
            log(System.Logger.Level.WARNING, "Couldn't write " + draft, e);
            whole = false;
        }
        if (!whole) {
            return remove(draft) ? failed
                    : failed + " A part of it may be there as " + draft.getFileName() + ", which isn't whole.";
        }
        Optional<Move> move = moveToFree(draft, stem, ending);
        // A drive may say that a move failed although it happened.
        boolean moved = move.isPresent() && (move.get().done() || isGone(draft) && !isGone(move.get().to()));
        Path at = moved ? move.get().to() : draft;
        String other = move.filter(made -> !moved && !isGone(made.to()))
                .map(made -> " A file called " + made.to().getFileName() + " may be there, and it may not be whole.")
                .orElse("");
        Boolean same = reads(at, bytes);
        if (same == null) {
            return unchecked + at.getFileName() + ", and it couldn't be checked yet." + other;
        }
        return same ? kept + at.getFileName() + "." + other
                : failed + " A part of it may be there as " + at.getFileName() + ", which isn't whole." + other;
    }

    /** Whether a file that was written holds these bytes, or null when it can't be read. */
    private Boolean reads(Path file, byte[] bytes) {
        try {
            return Arrays.equals(lookPatiently(file), bytes);
        } catch (IOException | RuntimeException e) {
            log(System.Logger.Level.WARNING, "Couldn't read " + file, e);
            return null;
        }
    }

    private boolean isThere(Path file) {
        try {
            return disk.kind(file) == Disk.Kind.FILE;
        } catch (IOException | RuntimeException e) {
            log(System.Logger.Level.DEBUG, "Couldn't look at " + file, e);
            return false;
        }
    }

    private boolean isGone(Path file) {
        try {
            return disk.isFolder(folder) && disk.kind(file) == Disk.Kind.MISSING;
        } catch (IOException | RuntimeException e) {
            log(System.Logger.Level.DEBUG, "Couldn't look at " + file, e);
            return false;
        }
    }

    /** Old temporary files of saves that were killed. Nothing depends on this working. */
    private void removeLeftovers() {
        try {
            Instant oldest = Instant.now().minus(LEFTOVER_AGE);
            for (String entry : disk.list(folder)) {
                Path file = folder.resolve(entry);
                if (TEMPORARY.matcher(entry).matches() && disk.kind(file) == Disk.Kind.FILE
                        && disk.modified(file).isBefore(oldest)) {
                    remove(file);
                }
            }
        } catch (IOException | RuntimeException e) {
            log(System.Logger.Level.DEBUG, "Couldn't remove old files in " + folder, e);
        }
    }

    private String doNotSew() {
        return ProjectFiles.isProject(name) ? ""
                : " Don't sew a file called " + name + " from that folder before you have saved it again.";
    }

    private boolean holds(Path file, byte[] bytes) throws IOException {
        return Arrays.equals(disk.read(file, bytes.length + 1), bytes);
    }

    private static Path companion(Path file) {
        return file.resolveSibling("._" + file.getFileName());
    }

    /** Deletes the {@code ._} file beside a file that was just written, if it is what a Mac puts there. */
    private void removeCompanion(Path written) throws IOException {
        Path companion = companion(written);
        if (disk.kind(companion) == Disk.Kind.FILE
                && Arrays.equals(disk.read(companion, APPLE_DOUBLE.length), APPLE_DOUBLE)) {
            disk.delete(companion);
        }
    }

    private static void log(System.Logger.Level level, String what, Exception e) {
        System.getLogger(SafeWrite.class.getName()).log(level, what, e);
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
