// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel.Fact;
import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel.ThreadRow;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Severity;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DesignFactsViewModelTest {
    /** A number directly before "mm" or "in", as a length is written. */
    private static final Pattern MILLIMETERS = Pattern.compile("\\d mm\\b");
    private static final Pattern INCHES = Pattern.compile("\\d in\\b");

    @TempDir
    Path folder;

    private final Deque<Runnable> background = new ArrayDeque<>();
    private final Deque<Runnable> userInterface = new ArrayDeque<>();
    private final MachineViewModel machines = new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID));
    private StitchPlan next;
    private DesignViewModel designs;
    private DesignFactsViewModel model;
    private Path file;

    @BeforeEach
    void setUp() throws Exception {
        designs = new DesignViewModel(_ -> new DecodedDesign(next, "", List.of()), Runnable::run, Runnable::run);
        model = new DesignFactsViewModel(designs, machines, background::add, userInterface::add);
        file = Files.write(folder.resolve("rose.pes"), new byte[] {1});
    }

    private void open(StitchPlan plan) {
        next = plan;
        designs.open(file);
    }

    private void finishChecks() {
        while (!background.isEmpty()) {
            background.remove().run();
        }
        while (!userInterface.isEmpty()) {
            userInterface.remove().run();
        }
    }

    @Test
    void saysInOneLineHowManyEndsWereLockedAndTrimsAdded() {
        open(plan(block(1, 0, 3, 6)));
        assertThat(model.factsProperty().get()).extracting(Fact::name).doesNotContain("Locks and trims");

        designs.add(List.of(file));
        finishChecks();

        assertThat(model.factsProperty().get()).filteredOn(fact -> fact.name().equals("Locks and trims"))
                .extracting(Fact::value).singleElement().asString()
                .matches("\\d thread ends? locked, \\d trims? added");
    }

    /** Two designs of 50,000 stitches leave no room for a lock. A design of one needle point holds nothing. */
    @Test
    void warnsOfEndsThatStayOpenButNotOfASingleNeedlePoint() {
        double[] xs = new double[50_000];
        for (int i = 0; i < xs.length; i++) {
            xs[i] = i % 200 * 0.4 - 40;
        }
        open(plan(block(1, xs)));
        designs.add(List.of(file));
        finishChecks();

        assertThat(model.findingsProperty().get()).filteredOn(finding -> finding.code().equals("OPEN_ENDS"))
                .singleElement()
                .satisfies(finding -> {
                    assertThat(finding.severity()).isEqualTo(Severity.WARNING);
                    assertThat(finding.message()).startsWith("4 thread ends have no lock, because the ")
                            .contains("100,000 stitches", "can come undone", "fewer stitches", "drop of glue");
                });
        assertThat(model.factsProperty().get()).extracting(Fact::value)
                .noneMatch(value -> value.contains("can't be locked"));

        next = plan(block(1, 0));
        designs.open(file);
        designs.add(List.of(file));
        finishChecks();

        assertThat(model.findingsProperty().get()).extracting(Finding::code).doesNotContain("OPEN_ENDS");
    }

    private static StitchBlock block(int color, double... xs) {
        List<Command> commands = new ArrayList<>();
        if (xs.length > 0) {
            commands.add(new Command.Jump(new Point(xs[0], 0)));
        }
        for (double x : xs) {
            commands.add(new Command.Stitch(new Point(x, 0)));
        }
        return new StitchBlock(PecPalette.threads().get(color), commands);
    }

    private static StitchPlan plan(StitchBlock... blocks) {
        return new StitchPlan(List.of(blocks));
    }

    /** Too wide for the field, with stitches that are too long and too short. */
    private static StitchPlan troubled() {
        return plan(block(1, -70, -67, -40, -39.9, -39.8, -39.7, -39.6, -37, -10, 20, 50, 70), block(2, 0, 3));
    }

    private Stream<String> everyText() {
        return Stream.of(
                        model.factsProperty().get().stream().map(Fact::value),
                        model.machineFactsProperty().get().stream().map(Fact::value),
                        model.threadsProperty().get().stream().map(ThreadRow::stitches),
                        model.findingsProperty().get().stream().map(Finding::message))
                .flatMap(texts -> texts);
    }

    private String fact(String name) {
        return model.factsProperty().get().stream().filter(fact -> fact.name().equals(name)).findFirst()
                .orElseThrow().value();
    }

    @Test
    void showsNothingAboutADesignBeforeOneIsOpen() {
        assertThat(model.factsProperty().get()).isEmpty();
        assertThat(model.threadsProperty().get()).isEmpty();
        assertThat(model.findingsProperty().get()).isEmpty();
        assertThat(model.checkStatusProperty().get()).isEmpty();
        assertThat(model.machineFactsProperty().get()).extracting(Fact::value)
                .containsExactly("Brother SE700", "100.0 × 100.0 mm");
    }

    @Test
    void showsTheFactsAndThreadsOfThePlan() {
        open(plan(block(1, 0, 3, 6), block(2, 0)));
        finishChecks();

        assertThat(model.factsProperty().get()).extracting(Fact::value)
                .containsExactly("rose.pes", "6.0 × 0.0 mm", "4", "1", "About 1 minute");
        assertThat(model.threadsProperty().get()).extracting(ThreadRow::stitches)
                .containsExactly("3 stitches", "1 stitch");
        assertThat(model.threadsProperty().get().getFirst().name()).isEqualTo(PecPalette.threads().get(1).name());
        assertThat(model.findingsProperty().get()).isEmpty();
        assertThat(model.checkStatusProperty().get()).isEqualTo("No problems found for the Brother SE700.");
    }

    @Test
    void anEmptyDesignHasNothingToSew() {
        open(plan());
        finishChecks();

        assertThat(fact("Size")).isEqualTo("No stitches");
        assertThat(fact("Sewing time (estimate)")).isEqualTo("Nothing to sew");
        assertThat(model.findingsProperty().get()).extracting(Finding::code).containsExactly("EMPTY");
    }

    @Test
    void theUnitChangesEveryLengthOnScreen() {
        open(troubled());
        finishChecks();
        List<String> millimeters = everyText().toList();
        assertThat(model.findingsProperty().get()).extracting(Finding::code)
                .contains("OUTSIDE_FIELD", "LONG_STITCH", "SHORT_STITCH");
        assertThat(millimeters).noneMatch(text -> INCHES.matcher(text).find());

        machines.unitProperty().set(LengthUnit.INCHES);
        finishChecks();
        List<String> inches = everyText().toList();

        assertThat(inches).noneMatch(text -> MILLIMETERS.matcher(text).find());
        assertThat(inches).hasSameSizeAs(millimeters);
        for (int i = 0; i < inches.size(); i++) {
            assertThat(INCHES.matcher(inches.get(i)).find())
                    .as(millimeters.get(i))
                    .isEqualTo(MILLIMETERS.matcher(millimeters.get(i)).find());
        }
        assertThat(inches).anyMatch(text -> text.contains("too big for the 3.937 × 3.937 in field"))
                .anyMatch(text -> text.contains("longer than 0.476 in"))
                .anyMatch(text -> text.contains("shorter than 0.012 in"));
    }

    @Test
    void errorsComeFirst() {
        open(troubled());
        finishChecks();

        assertThat(model.findingsProperty().get()).extracting(Finding::severity).isSorted()
                .startsWith(Severity.ERROR);
    }

    @Test
    void showsWhatThePreferredFormatCannotHold() {
        StitchBlock[] blocks = new StitchBlock[300];
        for (int i = 0; i < blocks.length; i++) {
            blocks[i] = block(i % 60 + 1, 0, 3);
        }

        open(plan(blocks));
        finishChecks();

        assertThat(model.findingsProperty().get()).extracting(Finding::code).containsExactly("FORMAT_LIMIT");
    }

    @Test
    void showsTheFactsOfANewPlanBeforeItsCheckIsDone() {
        open(plan(block(1, 0, 3)));
        finishChecks();

        open(plan(block(2, 0, 3), block(3, 0, 3)));

        assertThat(fact("Thread changes")).isEqualTo("1");
        assertThat(model.threadsProperty().get()).hasSize(2);
        assertThat(model.checkStatusProperty().get()).isEqualTo("Checking the layout…");
    }

    @Test
    void checksInTheBackgroundAndDropsTheFindingsOfTheDesignBefore() {
        open(plan());
        finishChecks();

        open(troubled());

        assertThat(model.findingsProperty().get()).isEmpty();
        assertThat(background).hasSize(1);
        finishChecks();
        assertThat(model.findingsProperty().get()).isNotEmpty();
    }

    @Test
    void findingsInTheOldUnitGoAtOnce() {
        open(troubled());
        finishChecks();

        machines.unitProperty().set(LengthUnit.INCHES);

        assertThat(model.findingsProperty().get()).isEmpty();
        assertThat(model.checkStatusProperty().get()).isEqualTo("Checking the layout…");
    }

    @Test
    void aDesignThatIsBarelyTooWideDoesNotReadAsWideAsTheField() {
        machines.unitProperty().set(LengthUnit.INCHES);
        open(plan(block(1, -50.1, -45, -40, 40, 45, 50)));
        finishChecks();

        assertThat(model.findingsProperty().get()).extracting(Finding::message)
                .anyMatch(message -> message.contains("3.941 × 0.000 in, too big for the 3.937 × 3.937 in field"));
    }

    /** As many different threads as a PES file can tell apart, and one block more with the first of them. */
    private static StitchPlan fullOfThreads() {
        StitchBlock[] blocks = new StitchBlock[65];
        for (int i = 0; i < blocks.length; i++) {
            blocks[i] = block(i % 64, 0, 3);
        }
        return plan(blocks);
    }

    private static final ThreadColor OWN = new ThreadColor(0x123456, "My navy", "", "7");

    private List<String> codes() {
        return model.findingsProperty().get().stream().map(Finding::code).toList();
    }

    @Test
    void aRecolorOfTheSameDesignIsShownAndCheckedAnew() {
        open(plan(block(1, 0, 3), block(2, 5, 8)));
        finishChecks();
        assertThat(model.checkedPlanProperty().get()).isSameAs(designs.planProperty().get());
        OpenDesign design = designs.design().orElseThrow();

        designs.recolorBlock(0, OWN);

        assertThat(designs.design()).containsSame(design);
        assertThat(model.threadsProperty().get()).extracting(ThreadRow::name).first().isEqualTo("My navy");
        assertThat(model.checkedPlanProperty().get()).isNull();
        assertThat(model.checkStatusProperty().get()).isEqualTo("Checking the layout…");
        finishChecks();
        assertThat(model.checkedPlanProperty().get()).isSameAs(designs.planProperty().get());
    }

    @Test
    void theFindingsFollowARecolorAndItsReset() {
        open(fullOfThreads());
        finishChecks();
        assertThat(codes()).doesNotContain("FORMAT_LIMIT");

        designs.recolorBlock(64, OWN);
        finishChecks();
        assertThat(codes()).contains("FORMAT_LIMIT");
        assertThat(model.threadsProperty().get().get(64).name()).isEqualTo("My navy");

        designs.resetColors();
        finishChecks();
        assertThat(codes()).doesNotContain("FORMAT_LIMIT");
    }

    @Test
    void anOlderCheckNeverReplacesANewerOne() {
        open(plan());
        background.remove().run();
        open(plan(block(1, 0, 3)));
        background.remove().run();

        userInterface.removeLast().run();
        userInterface.remove().run();

        assertThat(model.findingsProperty().get()).isEmpty();
        assertThat(model.checkStatusProperty().get()).startsWith("No problems");
    }

    @Test
    void aCheckThatNobodyWaitsForIsNotRun() {
        open(plan());
        open(troubled());

        background.remove().run();

        assertThat(userInterface).isEmpty();
    }

    @Test
    void saysTheTimeInWholeMinutesAndHours() {
        assertThat(DesignFactsViewModel.about(Duration.ofMillis(150))).isEqualTo("About 1 minute");
        assertThat(DesignFactsViewModel.about(Duration.ofSeconds(150))).isEqualTo("About 3 minutes");
        assertThat(DesignFactsViewModel.about(Duration.ofSeconds(59 * 60 + 29))).isEqualTo("About 59 minutes");
        assertThat(DesignFactsViewModel.about(Duration.ofSeconds(59 * 60 + 36))).isEqualTo("About 1 hour");
        assertThat(DesignFactsViewModel.about(Duration.ofMinutes(61))).isEqualTo("About 1 hour 1 minute");
        assertThat(DesignFactsViewModel.about(Duration.ofMinutes(260))).isEqualTo("About 4 hours 20 minutes");
    }
}
