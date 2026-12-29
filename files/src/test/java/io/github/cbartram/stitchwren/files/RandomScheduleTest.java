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
 * Many saves on a drive of its own making, on which every call can fail, cut the file it writes or renames, vanish, or
 * be followed by another program that replaces, deletes or holds the file that is saved.
 */
class RandomScheduleTest {
    private static final int SCHEDULES = 30_000;
    private static final Path FOLDER = Path.of("model").toAbsolutePath();

    /** The drive, and what happened on it to each content. */
    private static final class Model implements Disk {
        private final Map<String, byte[]> files = new LinkedHashMap<>();
        private final Random random;
        private final String target;
        private final double faults;
        private final boolean project;
        private final List<byte[]> written = new ArrayList<>();
        /** Contents that another program replaced or deleted, or that the drive cut. */
        private final List<byte[]> notOurDoing = new ArrayList<>();
        private int calls;
        private int others;
        private int lastOther = -1;
        private int lastLook = -1;
        private int held;
        private boolean gone;
        private byte[] firstLook;
        private boolean looked;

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
                throw new IOException("Input/output error");
            }
        }

        /** After a call, another program may get in. */
        private void end() {
            if (gone || !chance() || random.nextInt(2) == 0) {
                return;
            }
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
            end();
        }

        @Override
        public void write(Path file, byte[] content) throws IOException {
            begin();
            boolean cut = chance();
            files.put(name(file), cut ? cut(content) : content.clone());
            if (cut && random.nextBoolean()) {
                throw new IOException("No space left on device");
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
            if (name(to).equals(target) && replaced != null && lastOther >= lastLook) {
                notOurDoing.add(replaced);
            }
            boolean cut = chance();
            boolean thrown = cut && random.nextBoolean();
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
                    || content == null || content.length == 0;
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
            byte[] oldProject = wholeProject(1);
            byte[] newProject = wholeProject(2);
            for (int seed = 0; seed < SCHEDULES; seed++) {
                schedule(seed, false, "the old design".getBytes(), "the new design ".repeat(9).getBytes());
                schedule(seed, true, oldProject, newProject);
            }
        } finally {
            log.setLevel(level);
        }
    }

    private void schedule(int seed, boolean project, byte[] old, byte[] ours) {
        String target = project ? "work.stitchwren" : "rose.pes";
        Model drive = new Model(seed, target, project);
        boolean replacing = seed % 3 != 0;
        if (replacing) {
            drive.files.put(target, old);
        }
        Set<String> expected = replacing ? Set.of(ProjectFiles.digest(old)) : Set.of();

        SaveResult result = project
                ? ProjectFiles.save(drive, FOLDER.resolve(target), ours, false, expected)
                : SafeWrite.into(drive, FOLDER, target, ours, replacing, there ->
                        there == null || Arrays.equals(there, old)
                                ? Optional.empty() : Optional.of(new SaveResult.Changed(FOLDER.resolve(target))));

        check(seed, drive, result, replacing ? old : null, ours, project);
    }

    private void check(int seed, Model drive, SaveResult result, byte[] old, byte[] ours, boolean project) {
        String message = switch (result) {
            case SaveResult.Failed(String text) -> text;
            case SaveResult.Unconfirmed(_, String text) -> text;
            default -> "";
        };
        String where = "schedule " + seed + (project ? " project " : " design ") + result + " " + drive.files.keySet();
        boolean saved = result instanceof SaveResult.Saved;
        boolean lostSaid = message.contains("couldn't keep a whole copy");

        if (old != null && !saved && !lostSaid) {
            assertThat(drive.has(old) || drive.excused(old)).as("the old file, %s", where).isTrue();
        }
        for (byte[] other : drive.written) {
            boolean agreed = saved && Arrays.equals(other, drive.firstLook);
            assertThat(drive.has(other) || drive.excused(other) || agreed).as("the other's file, %s", where).isTrue();
        }
        byte[] there = drive.files.get(drive.target);
        boolean untouchedSince = drive.lastOther < drive.lastLook;
        if (saved && drive.lastOther < 0) {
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
        named(message, "is kept as (\\S+)\\.(?= |$)").ifPresent(
                name -> assertThat(drive.files.get(name)).as(where).isEqualTo(old));
        named(message, "is now called (\\S+)\\.(?= |$)").ifPresent(
                name -> assertThat(drive.files).as(where).containsKey(name));
        named(message, "beside it as (\\S+)\\.(?= |$)").ifPresent(
                name -> assertThat(drive.files.get(name)).as(where).isEqualTo(ours));
        if (message.contains("That is the file that was there before")) {
            assertThat(old).as(where).isNotNull();
        }
        if (message.contains("No unfinished file was left behind")) {
            assertThat(drive.files.keySet()).as(where).noneMatch(name -> name.endsWith(".tmp"));
        }
        if (message.contains("as it was") && untouchedSince) {
            assertThat(there).as(where).isEqualTo(old);
        }
        if (message.contains("There is no file called") && untouchedSince && !drive.gone) {
            assertThat(there).as(where).isNull();
        }
        drive.files.forEach((name, bytes) -> {
            if (name.endsWith(".tmp")) {
                assertThat(bytes.length).as("unfinished %s", where).isLessThanOrEqualTo(ours.length);
            }
        });
    }

    private static Optional<String> named(String message, String pattern) {
        Matcher found = Pattern.compile(pattern).matcher(message);
        return found.find() ? Optional.of(found.group(1)) : Optional.empty();
    }
}
