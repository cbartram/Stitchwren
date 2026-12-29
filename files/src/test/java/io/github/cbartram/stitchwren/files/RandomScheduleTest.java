// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.engine.document.Document;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Many pairs of saves on a drive of its own making, on which every call can fail, cut the file it writes or renames, vanish, or
 * be followed by another program that replaces, deletes or holds the file that is saved. Copies from earlier saves lie
 * beside it from the start, and many saves run while nothing goes wrong.
 */
class RandomScheduleTest {
    private static final int SCHEDULES = 30_000;
    private static final Path FOLDER = Path.of("model").toAbsolutePath();

    /** The drive, and what happened on it to each content. */
    private static final class Model implements Disk {
        private final Map<String, byte[]> files = new LinkedHashMap<>();
        private final Random random;
        private final String target;
        private double faults;
        private final boolean project;
        private final List<byte[]> written = new ArrayList<>();
        /** Contents that another program replaced or deleted, or that the drive cut. */
        private final List<byte[]> notOurDoing = new ArrayList<>();
        /** Contents that the drive cut while it said that it had written them. */
        private final List<byte[]> silentlyCut = new ArrayList<>();
        private int calls;
        private int others;
        private int lastOther = -1;
        private int lastLook = -1;
        private int held;
        private boolean gone;
        private byte[] firstLook;
        private boolean looked;
        /** Whether anything at all went wrong or got in the way during the running save. */
        private boolean troubled;
        private boolean temporaryWritten;
        /** The latest look at the file after the new one was written, which is the second look before the rename. */
        private int secondLook = -1;
        /** The names that the running save made. */
        private final Set<String> made = new HashSet<>();

        /** Starts to watch the next save, on a drive that is plugged in. */
        void nextSave() {
            written.clear();
            notOurDoing.clear();
            silentlyCut.clear();
            made.clear();
            lastOther = -1;
            lastLook = -1;
            secondLook = -1;
            temporaryWritten = false;
            looked = false;
            firstLook = null;
            troubled = false;
            gone = false;
        }

        Model(long seed, String target, boolean project) {
            this.random = new Random(seed);
            this.target = target;
            this.project = project;
            this.faults = 0.02 + random.nextDouble() * 0.2;
        }

        private boolean chance() {
            return random.nextDouble() < faults;
        }

        /** Before a call: it may fail, or the drive may vanish. */
        private void begin() throws IOException {
            calls++;
            gone |= chance() && random.nextInt(8) == 0;
            if (gone || chance() && random.nextInt(2) == 0) {
                troubled = true;
                throw new IOException("Input/output error");
            }
        }

        /** After a call, another program may get in. */
        private void end() {
            if (gone || !chance() || random.nextInt(2) == 0) {
                return;
            }
            troubled = true;
            int deed = random.nextInt(4);
            if (deed == 3) {
                held = 1 + random.nextInt(10);
                return;
            }
            byte[] there = files.get(target);
            if (there != null) {
                notOurDoing.add(there);
            }
            lastOther = calls;
            if (deed == 2) {
                files.remove(target);
            } else {
                byte[] other = other();
                written.add(other);
                files.put(target, other);
            }
        }

        private byte[] other() {
            others++;
            if (project && random.nextBoolean()) {
                return wholeProject(1000 + others);
            }
            return ("another program " + others + " ").repeat(1 + random.nextInt(8)).getBytes();
        }

        @Override
        public Kind kind(Path path) throws IOException {
            if (gone) {
                return Kind.MISSING;
            }
            begin();
            Kind kind = files.containsKey(name(path)) ? Kind.FILE : Kind.MISSING;
            if (kind == Kind.MISSING && name(path).equals(target)) {
                looked(null);
            }
            end();
            return kind;
        }

        private void looked(byte[] found) {
            lastLook = calls;
            if (temporaryWritten) {
                secondLook = calls;
            }
            if (!looked) {
                looked = true;
                firstLook = found;
            }
        }

        @Override
        public boolean isFolder(Path path) {
            return !gone;
        }

        @Override
        public List<String> list(Path folder) throws IOException {
            begin();
            List<String> names = List.copyOf(files.keySet());
            end();
            return names;
        }

        @Override
        public void create(Path file) throws IOException {
            begin();
            if (files.containsKey(name(file))) {
                throw new FileAlreadyExistsException(file.toString());
            }
            files.put(name(file), new byte[0]);
            made.add(name(file));
            end();
        }

        @Override
        public void write(Path file, byte[] content) throws IOException {
            begin();
            boolean cut = chance();
            troubled |= cut;
            temporaryWritten |= name(file).endsWith(".tmp");
            files.put(name(file), cut ? cut(content) : content.clone());
            if (cut && random.nextBoolean()) {
                throw new IOException("No space left on device");
            }
            if (cut) {
                silentlyCut.add(content);
            }
            end();
        }

        private byte[] cut(byte[] content) {
            byte[] part = Arrays.copyOf(content, random.nextInt(content.length + 1));
            if (part.length > 0 && random.nextBoolean()) {
                part[random.nextInt(part.length)] ^= 1;
            }
            return part;
        }

        @Override
        public void flush(Path file) throws IOException {
            begin();
            end();
        }

        @Override
        public void flushFolder(Path folder) throws IOException {
            begin();
            end();
        }

        @Override
        public byte[] read(Path file, int limit) throws IOException {
            begin();
            if (name(file).equals(target) && held > 0) {
                held--;
                troubled = true;
                throw new IOException("The file is in use");
            }
            byte[] found = files.get(name(file));
            if (found == null) {
                throw new NoSuchFileException(file.toString());
            }
            byte[] read = Arrays.copyOf(found, Math.min(limit, found.length));
            if (name(file).equals(target)) {
                looked(found);
            }
            end();
            return read;
        }

        @Override
        public void rename(Path from, Path to) throws IOException {
            begin();
            byte[] content = files.get(name(from));
            if (content == null) {
                throw new NoSuchFileException(from.toString());
            }
            byte[] replaced = files.get(name(to));
            // Between the last look and the rename nothing protects the file, as the document says.
            if (name(to).equals(target) && replaced != null && secondLook >= 0 && lastOther >= secondLook) {
                notOurDoing.add(replaced);
            }
            boolean cut = chance();
            boolean thrown = cut && random.nextBoolean();
            troubled |= cut;
            files.put(name(to), cut ? cut(content) : content);
            if (!thrown) {
                files.remove(name(from));
                if (cut) {
                    notOurDoing.add(content);
                }
            }
            if (thrown) {
                throw new IOException("Rename failed halfway");
            }
            end();
        }

        @Override
        public void delete(Path file) throws IOException {
            begin();
            byte[] content = files.get(name(file));
            boolean ours = name(file).matches("stitchwren-[0-9a-f]{8}\\.tmp") || name(file).startsWith("._")
                    || content == null || made.contains(name(file));
            assertThat(ours).as("deleted %s", file).isTrue();
            files.remove(name(file));
            end();
        }

        @Override
        public Instant modified(Path file) {
            return Instant.now();
        }

        @Override
        public boolean writable(Path file) {
            return true;
        }

        @Override
        public void pause(long millis) {
        }

        private static String name(Path path) {
            return path.getFileName().toString();
        }

        private boolean has(byte[] content) {
            return files.values().stream().anyMatch(bytes -> Arrays.equals(bytes, content));
        }

        private boolean excused(byte[] content) {
            return notOurDoing.stream().anyMatch(bytes -> Arrays.equals(bytes, content));
        }
    }

    private static byte[] wholeProject(int number) {
        try {
            return ProjectFiles.encode(Document.EMPTY, ("picture " + number).getBytes());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void nothingThatSomebodyWantsIsLostAndNothingFalseIsSaid() {
        Logger log = Logger.getLogger(SafeWrite.class.getName());
        Level level = log.getLevel();
        log.setLevel(Level.OFF);
        try {
            List<byte[]> projects = List.of(wholeProject(1), wholeProject(2), wholeProject(3));
            List<byte[]> designs = List.of("the old design".getBytes(), "the new design ".repeat(9).getBytes(),
                    "a newer design ".repeat(8).getBytes());
            for (int seed = 0; seed < SCHEDULES; seed++) {
                schedule(seed, false, designs);
                schedule(seed, true, projects);
            }
        } finally {
            log.setLevel(level);
        }
    }

    /** @param contents the file from before, the one that the first save writes, and one for the second save */
    private void schedule(int seed, boolean project, List<byte[]> contents) {
        String target = project ? "work.stitchwren" : "rose.pes";
        Model drive = new Model(seed, target, project);
        List<String> earlier = project
                ? List.of("work.stitchwren.before", "work.stitchwren.unchecked", "work-mine.stitchwren")
                : List.of("rose.pes.before", "rose.pes.unchecked", "rose.pes-2.before");
        for (String name : earlier) {
            if (drive.random.nextInt(3) == 0) {
                drive.files.put(name, ("kept earlier as " + name).getBytes());
            }
        }
        if (seed % 3 != 0) {
            drive.files.put(target, contents.get(0));
        }
        double faults = drive.faults;
        String lastWritten = null;
        byte[] ours = contents.get(1);
        for (int save = 1; save <= 2; save++) {
            drive.nextSave();
            drive.faults = drive.random.nextInt(4) == 0 ? 0 : faults;
            Map<String, byte[]> start = new LinkedHashMap<>(drive.files);
            byte[] agreed = start.get(target);
            SaveResult result = save(drive, project, agreed, ours, lastWritten);
            String where = "schedule " + seed + ", save " + save + (project ? " project " : " design ") + result
                    + " " + drive.files.keySet();
            check(drive, result, start, ours, lastWritten, project, where);

            lastWritten = result instanceof SaveResult.Unconfirmed ? ProjectFiles.digest(ours) : lastWritten;
            ours = drive.random.nextInt(3) == 0 ? ours : contents.get(2);
        }
    }

    /** A save by a person who agreed to replace what is under the name now, if anything. */
    private SaveResult save(Model drive, boolean project, byte[] agreed, byte[] ours, String lastWritten) {
        Path file = FOLDER.resolve(drive.target);
        if (project) {
            Set<String> expected = agreed == null ? Set.of() : Set.of(ProjectFiles.digest(agreed));
            return ProjectFiles.save(drive, file, ours, true, expected, lastWritten);
        }
        return SafeWrite.into(drive, FOLDER, drive.target, ours, agreed != null, there ->
                there == null || Arrays.equals(there, agreed)
                        ? Optional.empty() : Optional.of(new SaveResult.Changed(file)), lastWritten);
    }

    private void check(Model drive, SaveResult result, Map<String, byte[]> start, byte[] ours, String lastWritten,
                       boolean project, String where) {
        String message = switch (result) {
            case SaveResult.Failed(String text) -> text;
            case SaveResult.Unconfirmed(_, String text) -> text;
            default -> "";
        };
        boolean saved = result instanceof SaveResult.Saved;
        byte[] old = start.get(drive.target);
        byte[] there = drive.files.get(drive.target);
        boolean untouched = drive.lastOther < 0;

        // Bytes that another program left can look like a newer project, which is never replaced.
        if (!drive.troubled && !message.contains("made by a newer version")) {
            assertThat(result).as("a healthy drive, %s", where).isInstanceOf(SaveResult.Saved.class);
        }
        start.forEach((name, bytes) -> {
            if (!name.equals(drive.target) && !name.endsWith(".tmp")) {
                assertThat(drive.files.get(name)).as("%s from before, %s", name, where).isEqualTo(bytes);
            }
        });
        if (old != null && !saved && !message.contains("couldn't keep a whole copy")) {
            if (message.contains("No copy of the file from before was made")) {
                assertThat(ProjectFiles.digest(old)).as(where).isEqualTo(lastWritten);
                assertThat(drive.has(ours) || drive.excused(ours)).as("the new file, %s", where).isTrue();
            } else {
                // A copy that a drive cut without saying so, and then didn't let be read, can't be known to be cut.
                boolean unchecked = message.contains("couldn't be checked yet")
                        && drive.silentlyCut.stream().anyMatch(bytes -> Arrays.equals(bytes, old));
                assertThat(drive.has(old) || drive.excused(old) || unchecked).as("the old file, %s", where).isTrue();
            }
        }
        for (byte[] other : drive.written) {
            boolean replaced = saved && Arrays.equals(other, drive.firstLook);
            assertThat(drive.has(other) || drive.excused(other) || replaced).as("the other's file, %s", where).isTrue();
        }
        if (saved && untouched) {
            assertThat(there).as(where).isEqualTo(ours);
        }
        if (!project && there != null && !Arrays.equals(there, ours)) {
            if (result instanceof SaveResult.Unconfirmed) {
                assertThat(message).as(where).contains("Don't sew");
            } else if (!saved) {
                boolean somebodys = Arrays.equals(there, old) || drive.written.stream().anyMatch(o -> o == there);
                assertThat(somebodys).as(where).isTrue();
            }
        }
        drive.files.forEach((name, bytes) -> {
            if (name.equals(drive.target) || start.containsKey(name)) {
                return;
            }
            if (name.endsWith(".tmp")) {
                assertThat(saved && !drive.troubled).as("unfinished, %s", where).isFalse();
                if (!saved) {
                    assertThat(message).as("unfinished, %s", where).contains(name);
                }
                return;
            }
            assertThat(message).as("a file that nobody names, %s", where).contains(name);
            boolean whole = Arrays.equals(bytes, old) || Arrays.equals(bytes, ours);
            if (!name.endsWith(".unchecked") && !whole) {
                assertThat(message).as(where).containsAnyOf("may not be whole", "isn't whole", "couldn't be checked yet");
            }
        });
        said(drive, message, old, ours, where);
    }

    /** Every statement in a message holds. */
    private void said(Model drive, String message, byte[] old, byte[] ours, String where) {
        byte[] there = drive.files.get(drive.target);
        boolean untouched = drive.lastOther < 0;
        named(message, "is kept as (\\S+)\\.(?= |$)").ifPresent(
                name -> assertThat(drive.files.get(name)).as(where).isEqualTo(old));
        named(message, "is now called (\\S+)\\.(?= |$)").ifPresent(
                name -> assertThat(drive.files).as(where).containsKey(name));
        named(message, "beside it as (\\S+)\\.(?= |$)").ifPresent(
                name -> assertThat(drive.files.get(name)).as(where).isEqualTo(ours));
        if (old == null && untouched) {
            assertThat(message).as(where).doesNotContain("that is there", "that was there");
        }
        if (message.contains("No unfinished file was left behind")) {
            assertThat(drive.made).as(where)
                    .noneMatch(name -> name.endsWith(".tmp") && drive.files.containsKey(name));
        }
        if ((message.contains("as it was") || message.contains("nothing was changed")) && untouched) {
            assertThat(there).as(where).isEqualTo(old);
        }
        if (message.contains("There is no file called") && untouched && !drive.gone) {
            assertThat(there).as(where).isNull();
        }
    }

    private static Optional<String> named(String message, String pattern) {
        Matcher found = Pattern.compile(pattern).matcher(message);
        return found.find() ? Optional.of(found.group(1)) : Optional.empty();
    }
}
