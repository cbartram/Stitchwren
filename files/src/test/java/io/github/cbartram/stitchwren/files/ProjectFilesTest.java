// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectFilesTest {
    private static final byte[] GOOD = Projects.encoded(Projects.sample());

    @TempDir
    Path folder;

    private static byte[] with(String name, byte[] content) {
        Map<String, byte[]> entries = Projects.entries(GOOD);
        entries.put(name, content);
        return Projects.zip(entries);
    }

    private static byte[] described(UnaryOperator<String> change) {
        String json = new String(Projects.entries(GOOD).get("document.json"), UTF_8);
        String changed = change.apply(json);
        assertThat(changed).isNotEqualTo(json);
        return with("document.json", changed.getBytes(UTF_8));
    }

    private static byte[] replaced(String old, String next) {
        return described(json -> json.replaceFirst(old, next));
    }

    private static void refused(byte[] content, String words) {
        assertThatThrownBy(() -> ProjectFiles.decode(content))
                .isInstanceOf(DesignFormatException.class)
                .hasMessageContaining(words);
    }

    /** The files of the first version, which every later version has to open. Never write them again. */
    private static byte[] version1(String ending) throws IOException {
        try (InputStream in = ProjectFilesTest.class.getResourceAsStream("/projects/version-1." + ending)) {
            return in.readAllBytes();
        }
    }

    @Test
    void aProjectOfVersion1StillOpens() throws Exception {
        byte[] content = version1("stitchwren");

        Document document = ProjectFiles.decode(content);

        assertThat(document.lastId()).isEqualTo(2);
        assertThat(document.objects()).hasSize(2);
        assertThat(document.fewerThreadChanges()).isFalse();
        ImportedDesign rose = (ImportedDesign) document.objects().getFirst();
        assertThat(rose.file().name()).isEqualTo("Ros\u00e9 \ud83c\udf39.pes");
        assertThat(rose.transform()).isEqualTo(new Transform(45_050, -6_000, 33_333, true, 1.2345678901234567));
        assertThat(rose.threads()).isEqualTo(Map.of(
                0, new ThreadColor(0x12AB0F, "Moss \"green\"", "Own list", "A-7"),
                1, new ThreadColor(0, "", "", "")));
        assertThat(rose.source().blocks()).hasSize(4);
        ImportedDesign leaf = (ImportedDesign) document.objects().getLast();
        assertThat(leaf.file().format()).isEqualTo("dst");
        assertThat(leaf.transform()).isEqualTo(Transform.IDENTITY);
        assertThat(leaf.threads()).isEmpty();
        assertThat(document.fixes()).containsExactly(new Correction.RemoveEmptyParts(),
                new Correction.FitInField(100, 100, true), new Correction.MergeShortStitches(),
                new Correction.SplitLongStitches(), new Correction.JoinSameThread());
        assertThat(ProjectFiles.preview(content)).isPresent();
    }

    /**
     * When this fails, an old project sews differently than it did: a transform, a fix or one of its limits has
     * changed, or the locks and trims that a layout of several designs gets.
     */
    @Test
    void aProjectOfVersion1StillSewsTheSame() throws Exception {
        StitchPlan plan = PlanChain.run(ProjectFiles.decode(version1("stitchwren"))).plan();

        assertThat(new PesCodec().write(plan, new WriteOptions("version-1"))).isEqualTo(version1("pes"));
    }

    /** Two designs that lie apart, each with a red and then a blue part, sewn with fewer thread changes. */
    @Test
    void aProjectOfVersion1WithFewerThreadChangesOpensAndSewsTheSame() throws Exception {
        Document document = ProjectFiles.decode(version1("reordered.stitchwren"));

        assertThat(document.fewerThreadChanges()).isTrue();
        assertThat(document.objects()).hasSize(2);
        StitchPlan plan = PlanChain.run(document).plan();
        assertThat(plan.threadChanges()).isLessThan(
                PlanChain.run(document.withFewerThreadChanges(false)).plan().threadChanges());
        assertThat(new PesCodec().write(plan, new WriteOptions("version-1"))).isEqualTo(version1("reordered.pes"));
    }

    @Test
    void theSwitchIsOnlyWrittenWhenItIsOnAndHasToBeTrueOrFalse() throws Exception {
        assertThat(new String(Projects.entries(GOOD).get("document.json"), UTF_8))
                .doesNotContain("fewerThreadChanges");
        Document on = Projects.sample().withFewerThreadChanges(true);
        assertThat(new String(Projects.entries(Projects.encoded(on)).get("document.json"), UTF_8))
                .contains("\"fewerThreadChanges\" : true");
        assertThat(ProjectFiles.decode(replaced("\"lastId\" : 2", "\"lastId\" : 2, \"fewerThreadChanges\" : false"))
                .fewerThreadChanges()).isFalse();
        for (String wrong : new String[] {"1", "\"true\"", "null", "[]"}) {
            refused(replaced("\"lastId\" : 2", "\"lastId\" : 2, \"fewerThreadChanges\" : " + wrong), "damaged");
        }
    }

    @Test
    void namesThatPointOutsideAreRefused() {
        for (String name : new String[] {"../x.pes", "sources/../../x.pes", "/etc/passwd", "C:/x", "sources\\1.pes",
            "..", "sources/.."}) {
            refused(with(name, new byte[1]), "outside of itself");
        }
        assertThat(folder).isEmptyDirectory();
    }

    @Test
    void namesThatDifferOnlyInCapitalsOrNotAtAllAreRefused() {
        refused(with("Document.JSON", new byte[1]), "same name");
        Map<String, byte[]> entries = Projects.entries(GOOD);
        entries.put("sources/9.pes", new byte[1]);
        entries.put("sources/8.pes", new byte[1]);
        byte[] twice = Projects.zip(entries);
        String text = new String(twice, java.nio.charset.StandardCharsets.ISO_8859_1)
                .replace("sources/9.pes", "sources/8.pes");
        refused(text.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1), "same name");
    }

    @Test
    void whatTheDocumentHasNoUseForIsRefused() {
        refused(with("notes.txt", new byte[1]), "no use for (notes.txt)");
        refused(with("sources/99.pes", new byte[1]), "no use for");
        assertThat(opens(with("sources/", new byte[0]))).isTrue();
    }

    private static boolean opens(byte[] content) {
        try {
            ProjectFiles.decode(content);
            return true;
        } catch (DesignFormatException e) {
            return false;
        }
    }

    @Test
    void aSmallFileThatUnpacksToAHugeOneIsRefused() {
        byte[] bomb = with("preview.png", new byte[ProjectZip.MAX_PREVIEW + 1]);
        assertThat(bomb.length).isLessThan(100_000);
        refused(bomb, "unpacks to much more");

        Map<String, byte[]> many = Projects.entries(GOOD);
        for (int i = 10; i < 14; i++) {
            many.put("sources/" + i + ".pes", new byte[40 * 1024 * 1024]);
        }
        refused(Projects.zip(many), "unpacks to much more");
        refused(with("document.json", new byte[ProjectZip.MAX_DOCUMENT + 1]), "unpacks to much more");
    }

    @Test
    void thousandsOfEntriesAreRefused() {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        for (int i = 0; i < 5000; i++) {
            entries.put("sources/" + i + ".pes", new byte[0]);
        }
        refused(Projects.zip(entries), "too many files");
    }

    @Test
    void encryptedCutOffAndForeignFilesAreRefused() {
        byte[] encrypted = GOOD.clone();
        // The first flag of the first entry says that it is encrypted.
        encrypted[6] |= 1;
        refused(encrypted, "password");
        refused(java.util.Arrays.copyOf(GOOD, GOOD.length - 30), "damaged");
        refused(new byte[0], "isn't really a project");
        refused("Not a ZIP at all, but long enough to be looked at.".getBytes(UTF_8), "isn't really a project");
        refused(Projects.zip(Map.of("a.txt", new byte[1])), "isn't really a project");
    }

    @Test
    void aDescriptionThatIsNestedTooDeepIsRefused() {
        String deep = "[".repeat(100_000) + "]".repeat(100_000);
        refused(with("document.json", deep.getBytes(UTF_8)), "description of the project is damaged");
        refused(replaced("\"lastId\" : 2", "\"lastId\" : " + deep), "damaged");
    }

    @Test
    void wrongValuesAreRefused() {
        refused(replaced("\"lastId\" : 2", "\"lastId\" : \"2\""), "damaged");
        refused(replaced("\"lastId\" : 2", "\"lastId\" : 1"), "same number");
        refused(replaced("\"id\" : 2", "\"id\" : 1"), "same number");
        refused(replaced("\"id\" : 2", "\"id\" : 0"), "damaged");
        refused(replaced("\"scale\" : [0-9.]+", "\"scale\" : NaN"), "damaged");
        refused(replaced("\"scale\" : [0-9.]+", "\"scale\" : 1e999"), "damaged");
        refused(replaced("\"scale\" : [0-9.]+", "\"scale\" : 11"), "damaged");
        refused(replaced("\"widthMm\" : 100.0", "\"widthMm\" : -1"), "damaged");
        refused(replaced("\"mirrored\" : true", "\"mirrored\" : 1"), "damaged");
        refused(replaced("\"#12AB0F\"", "\"red\""), "damaged");
        refused(replaced("\"1\" : \\{", "\"7\" : {"), "damaged");
        refused(replaced("\"lastId\" : 2", "\"lastId\" : 2, \"lastId\" : 2"), "damaged");
        refused(replaced("\"sources/1.pes\"", "\"../1.pes\""), "damaged");
        refused(replaced("\"format\" : \"pes\"", "\"format\" : \"exe\""), "damaged");
    }

    @Test
    void whatThisVersionDoesNotKnowIsNotDroppedButRefused() {
        refused(replaced("\"lastId\" : 2", "\"lastId\" : 2, \"hoop\" : 1"), "doesn't know (hoop)");
        refused(replaced("\"mirrored\" : true", "\"mirrored\" : true, \"shear\" : 1"), "doesn't know (shear)");
        refused(replaced("importedDesign", "lettering"), "doesn't know");
        refused(replaced("mergeShortStitches", "sparkle"), "fix that this version");
    }

    @Test
    void aSourceThatIsMissingOrNoDesignIsRefused() {
        Map<String, byte[]> entries = Projects.entries(GOOD);
        entries.remove("sources/2.dst");
        refused(Projects.zip(entries), "leaf.dst is missing");
        refused(with("sources/1.pes", "hello".getBytes(UTF_8)), "is damaged");
        refused(with("sources/1.pes", Projects.entries(GOOD).get("sources/2.dst")), "is damaged");
    }

    @Test
    void aNewerProjectSaysSo() {
        for (String version : new String[] {"2", "99999999999999999999"}) {
            byte[] newer = described(json -> json.replace("\"schemaVersion\" : 1",
                    "\"schemaVersion\" : " + version + ", \"somethingNew\" : {}"));
            assertThatThrownBy(() -> ProjectFiles.decode(newer)).isInstanceOf(NewerProjectException.class)
                    .hasMessageContaining("newer version");
            assertThatThrownBy(() -> ProjectFiles.preview(newer)).isInstanceOf(NewerProjectException.class);
        }
    }

    @Test
    void theSameDocumentGivesTheSameBytesAndOneSourceIsKeptOnce() throws Exception {
        assertThat(Projects.encoded(Projects.sample())).isEqualTo(GOOD);
        byte[] rose = Projects.design("pes", 2, 3);
        Document twice = Projects.add(Projects.add(Document.EMPTY, "a.pes", "pes", rose), "b.pes", "pes", rose);

        assertThat(Projects.entries(Projects.encoded(twice))).containsOnlyKeys("document.json", "preview.png",
                "sources/1.pes");
        assertThat(ProjectFiles.decode(Projects.encoded(twice))).isEqualTo(twice);
        assertThat(Projects.entries(GOOD).get("sources/1.pes")).isEqualTo(Projects.design("pes", 3, 1));
    }

    @Test
    void moreThanAProjectCanHoldIsNotSaved() {
        Document document = Projects.sample().withFixes(java.util.Collections.nCopies(
                ProjectJson.MAX_FIXES + 1, new io.github.cbartram.stitchwren.engine.validate.Correction
                        .JoinSameThread()));

        assertThatThrownBy(() -> ProjectFiles.encode(document, new byte[0])).isInstanceOf(IOException.class)
                .hasMessageContaining("more than a project can hold");
    }

    /** Projects of a later version that break a limit or a rule of this one. */
    private static Map<String, byte[]> newerProjects() {
        byte[] two = described(json -> json.replace("\"schemaVersion\" : 1", "\"schemaVersion\" : 2"));
        String json = new String(Projects.entries(two).get("document.json"), UTF_8);
        Map<String, byte[]> newer = new LinkedHashMap<>();
        Map<String, byte[]> many = Projects.entries(two);
        for (int i = 0; i < 690; i++) {
            many.put("fonts/" + i, new byte[1]);
        }
        newer.put("690 entries", Projects.zip(many));
        Map<String, byte[]> large = Projects.entries(two);
        large.put("document.json",
                ("{\"first\" : \"" + "x".repeat(9 * 1024 * 1024) + "\"," + json.substring(1)).getBytes(UTF_8));
        newer.put("document of 9 MB", Projects.zip(large));
        Map<String, byte[]> colon = Projects.entries(two);
        colon.put("glyphs/a:b", new byte[1]);
        newer.put("a colon in a name", Projects.zip(colon));
        Map<String, byte[]> deep = Projects.entries(two);
        deep.put("document.json",
                ("{\"tree\" : " + "[".repeat(100) + "]".repeat(100) + "," + json.substring(1)).getBytes(UTF_8));
        newer.put("deep nesting", Projects.zip(deep));
        Map<String, byte[]> huge = Projects.entries(two);
        huge.put("video", new byte[65 * 1024 * 1024]);
        newer.put("a huge entry", Projects.zip(huge));
        return newer;
    }

    @Test
    void aNewerProjectIsNeverReplacedWhateverElseItHolds() throws Exception {
        for (Map.Entry<String, byte[]> newer : newerProjects().entrySet()) {
            Path file = Files.write(folder.resolve("newer.stitchwren"), newer.getValue());

            assertThatThrownBy(() -> ProjectFiles.decode(newer.getValue())).as(newer.getKey())
                    .isInstanceOf(NewerProjectException.class);
            assertThat(ProjectFiles.save(Disk.system(), file, GOOD)).as(newer.getKey())
                    .isInstanceOf(SaveResult.Failed.class);
            assertThat(file).as(newer.getKey()).hasBinaryContent(newer.getValue());
        }
    }

    @Test
    void theDocumentHasTheSameLineEndsOnEverySystem() {
        assertThat(new String(Projects.entries(GOOD).get("document.json"), UTF_8)).contains("\n")
                .doesNotContain("\r");
    }

    @Test
    void onlyUtf8Counts() {
        String json = new String(Projects.entries(GOOD).get("document.json"), UTF_8);

        refused(with("document.json", json.getBytes(java.nio.charset.StandardCharsets.UTF_16)), "damaged");
        refused(with("document.json", json.getBytes(java.nio.charset.StandardCharsets.UTF_16LE)), "damaged");
        refused(with("document.json", (((char) 0xFEFF) + json).getBytes(UTF_8)), "damaged");
        refused(with("document.json", json.replace("Own list", "Own " + (char) 0xFF)
                .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1)), "damaged");
    }

    @Test
    void aWrongCentralDirectoryIsRefused() {
        int end = GOOD.length - 22;
        int directory = java.nio.ByteBuffer.wrap(GOOD).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(end + 16);
        // The mark, flags, method, checksum, sizes, name length, place and name of the first entry, then the end.
        for (int at : new int[] {directory, directory + 8, directory + 10, directory + 16, directory + 20,
            directory + 24, directory + 28, directory + 42, directory + 46, end + 12, end + 16}) {
            byte[] wrong = GOOD.clone();
            wrong[at] ^= 1;
            assertThatThrownBy(() -> ProjectFiles.decode(wrong)).as("byte " + at)
                    .isInstanceOf(DesignFormatException.class);
        }
    }

    @Test
    void thePictureIsReadWithoutTheSources() throws Exception {
        byte[] content = GOOD.clone();
        // The first byte of the packed data of a source, which then can't be unpacked anymore.
        String name = "sources/1.pes";
        int data = new String(content, java.nio.charset.StandardCharsets.ISO_8859_1).indexOf(name) + name.length();
        content[data] = 7;

        assertThat(ProjectFiles.preview(content)).contains(new byte[] {1, 2, 3});
    }

    @Test
    void aFileThatCannotBeReadIsOnlyReplacedWhenThePersonSaysSo() throws Exception {
        for (byte[] unreadable : new byte[][] {"nonsense".getBytes(UTF_8), new byte[0],
            java.util.Arrays.copyOf(GOOD, 20)}) {
            Path file = Files.write(folder.resolve("unreadable.stitchwren"), unreadable);

            assertThat(ProjectFiles.save(Disk.system(), file, GOOD)).isInstanceOf(SaveResult.Exists.class);
            assertThat(file).hasBinaryContent(unreadable);
            assertThat(ProjectFiles.save(Disk.system(), file, GOOD, true)).isInstanceOf(SaveResult.Saved.class);
            assertThat(file).hasBinaryContent(GOOD);
        }
        byte[] newer = described(json -> json.replace("\"schemaVersion\" : 1", "\"schemaVersion\" : 2"));
        Path file = Files.write(folder.resolve("newer.stitchwren"), newer);
        assertThat(ProjectFiles.save(Disk.system(), file, GOOD, true)).isInstanceOf(SaveResult.Failed.class);
        assertThat(file).hasBinaryContent(newer);
    }

    /** A disk on which one step fails. */
    private static Disk failing(String step, String reason) {
        Disk real = Disk.system();
        InvocationHandler handler = (_, method, arguments) -> {
            if (method.getName().equals(step)) {
                throw new IOException(reason);
            }
            try {
                return method.invoke(real, arguments);
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw e.getCause();
            }
        };
        return (Disk) Proxy.newProxyInstance(Disk.class.getClassLoader(), new Class<?>[] {Disk.class}, handler);
    }

    @Test
    void aSaveThatFailsNeverCostsTheOldFile() throws Exception {
        Path file = Files.write(folder.resolve("work.stitchwren"), GOOD);
        byte[] next = Projects.encoded(Document.EMPTY);

        for (String step : new String[] {"create", "write", "flush", "rename"}) {
            SaveResult result = ProjectFiles.save(failing(step, "No space left on device"), file, next);

            assertThat(result).as(step).isInstanceOf(SaveResult.Failed.class);
            assertThat(file).as(step).hasBinaryContent(GOOD);
            assertThat(folder.toFile().list()).as(step).containsExactly("work.stitchwren");
        }
        assertThat(((SaveResult.Failed) ProjectFiles.save(failing("write", "No space left on device"), file, next))
                .message()).contains("enough room");
    }

    @Test
    void aFolderThatIsGoneIsSaid() {
        SaveResult result = ProjectFiles.save(Disk.system(), folder.resolve("gone").resolve("a.stitchwren"), GOOD);

        assertThat(result).isInstanceOfSatisfying(SaveResult.Failed.class,
                failed -> assertThat(failed.message()).contains("doesn't exist"));
    }

    @Test
    void aReadOnlyFileAndANewerProjectStayAsTheyAre() throws Exception {
        Path locked = Files.write(folder.resolve("locked.stitchwren"), GOOD);
        assertThat(locked.toFile().setWritable(false)).isTrue();
        try {
            org.junit.jupiter.api.Assumptions.assumeFalse(Files.isWritable(locked));
            assertThat(ProjectFiles.save(Disk.system(), locked, Projects.encoded(Document.EMPTY)))
                    .isInstanceOfSatisfying(SaveResult.Failed.class,
                            failed -> assertThat(failed.message()).contains("can only be read"));
            assertThat(locked).hasBinaryContent(GOOD);
        } finally {
            locked.toFile().setWritable(true);
        }
        byte[] newer = described(json -> json.replace("\"schemaVersion\" : 1", "\"schemaVersion\" : 2"));
        Path file = Files.write(folder.resolve("newer.stitchwren"), newer);

        assertThat(ProjectFiles.save(Disk.system(), file, GOOD)).isInstanceOfSatisfying(SaveResult.Failed.class,
                failed -> assertThat(failed.message()).contains("newer version"));
        assertThat(file).hasBinaryContent(newer);
    }
}
