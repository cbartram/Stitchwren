// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DesignViewModelTest {
    @TempDir
    Path folder;

    private final DesignViewModel designs = new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run);

    private static StitchPlan plan(int blocks) {
        List<StitchBlock> list = new ArrayList<>();
        for (int i = 0; i < blocks; i++) {
            ThreadColor thread = PecPalette.threads().get(i % 60 + 1);
            list.add(new StitchBlock(thread, List.of(new Command.Jump(new Point(i, 0)),
                    new Command.Stitch(new Point(i, 0)), new Command.Stitch(new Point(i, 2)))));
        }
        return new StitchPlan(list);
    }

    private Path pes(String name, int blocks) throws Exception {
        return Files.write(folder.resolve(name), new PesCodec().write(plan(blocks), new WriteOptions("test")));
    }

    private Problem problem() {
        return designs.problemProperty().get();
    }

    @Test
    void opensAGoodFile() throws Exception {
        Path file = pes("rose.PES", 3);

        designs.open(file);

        OpenDesign design = designs.design().orElseThrow();
        assertThat(design.name()).isEqualTo("rose.PES");
        assertThat(design.file()).isEqualTo(file);
        assertThat(design.plan().blocks()).hasSize(3);
        assertThat(designs.planProperty().get()).isSameAs(design.plan());
        assertThat(problem()).isNull();
        assertThat(designs.loadingProperty().get()).isFalse();
        assertThat(designs.selectedBlockProperty().get()).isEqualTo(DesignViewModel.NO_BLOCK);
    }

    @Test
    void keepsTheWarningsOfTheReader() throws Exception {
        Path file = Files.write(folder.resolve("plain.dst"),
                new DstCodec().write(plan(2), new WriteOptions("plain")));

        designs.open(file);

        assertThat(designs.design().orElseThrow().warnings()).isNotEmpty();
    }

    @Test
    void aBrokenFileLeavesTheOpenDesign() throws Exception {
        designs.open(pes("good.pes", 2));
        Path broken = Files.writeString(folder.resolve("broken.pes"), "#PES0001 and then nonsense");

        designs.open(broken);

        assertThat(problem().title()).isEqualTo("broken.pes can't be opened");
        assertThat(problem().detail()).matches("The (file|stitch data|part of the file)[^.]*\\.");
        assertThat(designs.design().orElseThrow().name()).isEqualTo("good.pes");
        assertThat(designs.loadingProperty().get()).isFalse();
    }

    @Test
    void refusesAFileOfAnotherType() throws Exception {
        designs.open(Files.writeString(folder.resolve("photo.png"), "picture"));

        assertThat(problem().detail()).isEqualTo("Stitchwren opens .pes, .dst and .stitchwren files only.");
        assertThat(designs.design()).isEmpty();
    }

    @Test
    void explainsAnEmptyFileAFolderAndAMissingFile() throws Exception {
        designs.open(Files.createFile(folder.resolve("empty.pes")));
        assertThat(problem().detail()).startsWith("The file is empty.");

        designs.open(Files.createDirectory(folder.resolve("designs.pes")));
        assertThat(problem().detail()).startsWith("This is a folder.");

        designs.open(folder.resolve("gone.pes"));
        assertThat(problem().detail()).startsWith("The file isn't there.");
        assertThat(designs.design()).isEmpty();
    }

    @Test
    void asksForOneFileWhenSeveralAreDropped() throws Exception {
        designs.open(pes("first.pes", 1));

        designs.open(List.of(pes("a.pes", 1), pes("b.pes", 1)));

        assertThat(problem().detail()).isEqualTo("You chose 2 files. Choose just one of them.");
        assertThat(designs.design().orElseThrow().name()).isEqualTo("first.pes");
    }

    @Test
    void anEmptyListDoesNothing() {
        designs.open(List.of());

        assertThat(problem()).isNull();
    }

    @Test
    void putsReadFailuresInPlainWords() throws Exception {
        Path file = pes("locked.pes", 1);
        DesignViewModel locked = new DesignViewModel(path -> {
            throw new AccessDeniedException(path.toString());
        }, Runnable::run, Runnable::run);
        locked.open(file);
        assertThat(locked.problemProperty().get().detail()).startsWith("The computer didn't allow reading it.");

        DesignViewModel large = new DesignViewModel(path -> {
            throw new IOException("too large to be an embroidery design");
        }, Runnable::run, Runnable::run);
        large.open(file);
        assertThat(large.problemProperty().get().detail()).isEqualTo("Too large to be an embroidery design.");

        DesignViewModel faulty = new DesignViewModel(path -> {
            throw new IllegalStateException("a fault made for this test");
        }, Runnable::run, Runnable::run);
        faulty.open(file);
        assertThat(faulty.problemProperty().get().detail()).startsWith("Stitchwren ran into a fault");
        assertThat(faulty.loadingProperty().get()).isFalse();
    }

    @Test
    void refusesAFileThatIsTooLargeWithoutShowingItsPath() throws Exception {
        Path file = folder.resolve("huge.pes");
        try (RandomAccessFile huge = new RandomAccessFile(file.toFile(), "rw")) {
            huge.setLength(DesignFiles.MAX_FILE_SIZE + 1);
        }

        designs.open(file);

        assertThat(problem().detail()).isEqualTo("The file is too large to be an embroidery design.");
    }

    @Test
    void aSlowOlderFileNeverReplacesANewerOne() throws Exception {
        Queue<Runnable> waiting = new ArrayDeque<>();
        DesignViewModel slow = new DesignViewModel(path -> new DecodedDesign(plan(1), "", List.of()),
                waiting::add, Runnable::run);
        slow.open(pes("old.pes", 1));
        slow.open(pes("new.pes", 1));
        Runnable old = waiting.remove();

        waiting.remove().run();
        old.run();

        assertThat(slow.design().orElseThrow().name()).isEqualTo("new.pes");
        assertThat(slow.loadingProperty().get()).isFalse();
    }

    @Test
    void anOlderFileThatFinishesFirstIsNotShown() throws Exception {
        Queue<Runnable> waiting = new ArrayDeque<>();
        DesignViewModel slow = new DesignViewModel(path -> new DecodedDesign(plan(1), "", List.of()),
                waiting::add, Runnable::run);
        slow.open(pes("old.pes", 1));
        slow.open(pes("new.pes", 1));

        waiting.remove().run();

        assertThat(slow.design()).isEmpty();
        assertThat(slow.loadingProperty().get()).isTrue();
    }

    @Test
    void changesNothingUntilTheUserInterfaceThreadRuns() throws Exception {
        Queue<Runnable> waiting = new ArrayDeque<>();
        DesignViewModel queued = new DesignViewModel(DesignFiles::read, Runnable::run, waiting::add);
        List<Object> changes = new ArrayList<>();
        queued.open(pes("good.pes", 2));
        queued.designProperty().addListener((_, _, _) -> changes.add("design"));
        queued.planProperty().addListener((_, _, _) -> changes.add("plan"));
        queued.problemProperty().addListener((_, _, _) -> changes.add("problem"));
        queued.loadingProperty().addListener((_, _, _) -> changes.add("loading"));

        assertThat(changes).isEmpty();
        assertThat(queued.design()).isEmpty();
        waiting.remove().run();
        assertThat(changes).containsExactlyInAnyOrder("design", "plan", "loading");

        queued.open(folder.resolve("gone.pes"));
        changes.clear();
        assertThat(queued.problemProperty().get()).isNull();
        waiting.remove().run();
        assertThat(changes).containsExactlyInAnyOrder("problem", "loading");
    }

    @Test
    void selectsBlocksWithinTheDesign() throws Exception {
        designs.moveSelection(1);
        assertThat(designs.selectedBlockProperty().get()).isEqualTo(DesignViewModel.NO_BLOCK);
        designs.open(pes("three.pes", 3));

        designs.moveSelection(1);
        assertThat(designs.selectedBlockProperty().get()).isZero();
        designs.moveSelection(5);
        assertThat(designs.selectedBlockProperty().get()).isEqualTo(2);
        designs.select(3);
        assertThat(designs.selectedBlockProperty().get()).isEqualTo(DesignViewModel.NO_BLOCK);
        designs.moveSelection(-1);
        assertThat(designs.selectedBlockProperty().get()).isEqualTo(2);
    }

    @Test
    void aNewDesignStartsWithoutASelection() throws Exception {
        designs.open(pes("one.pes", 3));
        designs.select(1);
        List<Integer> selectedWhenThePlanChanged = new ArrayList<>();
        designs.planProperty().addListener(_ -> selectedWhenThePlanChanged.add(
                designs.selectedBlockProperty().get()));

        designs.open(pes("two.pes", 2));

        assertThat(selectedWhenThePlanChanged).containsExactly(DesignViewModel.NO_BLOCK);
    }
}
