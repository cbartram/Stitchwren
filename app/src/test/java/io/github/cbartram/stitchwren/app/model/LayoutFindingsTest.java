// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Fix;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What the check says about a design that is too large, and about designs outside of the field. */
class LayoutFindingsTest {
    @TempDir
    private Path folder;
    private DesignViewModel designs;
    private DesignFactsViewModel facts;

    /** Opens square designs of these sizes, one file each, named a.pes, b.pes and so on. */
    private void open(double... sizes) throws IOException {
        open(Arrays.stream(sizes).mapToObj(LayoutFindingsTest::square).toArray(StitchPlan[]::new));
    }

    private void open(StitchPlan... plans) throws IOException {
        List<Path> files = new ArrayList<>();
        for (int i = 0; i < plans.length; i++) {
            files.add(Files.writeString(folder.resolve((char) ('a' + i) + ".pes"), Integer.toString(i)));
        }
        DesignReader reader = path -> new DecodedDesign(plans[path.getFileName().toString().charAt(0) - 'a'], "",
                List.of());
        designs = new DesignViewModel(reader, Runnable::run, Runnable::run);
        designs.open(files.getFirst());
        if (files.size() > 1) {
            designs.add(files.subList(1, files.size()));
        }
        facts = new DesignFactsViewModel(designs,
                new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID)), Runnable::run,
                Runnable::run);
    }

    private static StitchPlan square(double size) {
        List<Command> commands = new ArrayList<>();
        for (int row = 0; row <= size / 5; row++) {
            for (int column = 0; column <= size / 5; column++) {
                commands.add(new Command.Stitch(new Point(column * 5 - size / 2, row * 5 - size / 2)));
            }
        }
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(0x204060, "Blue", "", ""), commands)));
    }

    private void move(int number, double x) {
        ObjectId id = designs.documentProperty().get().objects().get(number).id();
        designs.transform("Move design", Map.of(id, Transform.IDENTITY.movedTo(x, 0)));
    }

    private Finding outside() {
        return facts.findingsProperty().get().stream()
                .filter(finding -> finding.code().equals("OUTSIDE_FIELD"))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void theDesignThatIsOutsideIsNamedWithHowFar() throws IOException {
        open(30, 30);
        move(0, -20);
        move(1, 40);

        assertThat(outside().message())
                .startsWith("b.pes lies 5.0 mm outside of the 100.0 × 100.0 mm sewing field")
                .contains("Move it back.", "click Center everything");
        assertThat(outside().fix()).map(Fix::label).contains("Center everything");

        designs.applyFix(outside(), facts.checkedPlanProperty().get());

        assertThat(designs.undoNameProperty().get()).isEqualTo("\"Center everything\"");
        assertThat(designs.fixedProperty().get()).containsExactly("Center everything");
    }

    @Test
    void severalDesignsOutsideAreAllNamedAndShrinkingSaysThatItShrinksEverything() throws IOException {
        open(50, 50);
        move(0, -27);
        move(1, 30);
        assertThat(outside().message())
                .contains("a.pes by 2.0 mm and b.pes by 5.0 mm", "Move them back.", "Shrink everything to fit",
                        "every design", "also those inside")
                .doesNotContain("The design");
        assertThat(outside().fix()).map(Fix::label).contains("Shrink everything to fit");

        move(1, 80);

        assertThat(outside().message()).contains("Move them back.").doesNotContain("Shrink", "can't be sewn");
        assertThat(outside().fix()).isEmpty();
    }

    @Test
    void oneDesignThatIsTooLargeIsSentToFitToTheHoop() throws IOException {
        open(140);

        assertThat(outside().message())
                .startsWith("The design is 140.0 × 140.0 mm, too big")
                .contains("choose Fit to the hoop", "tab Designs", "about 29 %", "keeps every stitch")
                .doesNotContain("can't be sewn");
    }

    /** A small square that the hoop leaves far to both sides without sewing. */
    private static StitchPlan wideWay() {
        List<Command> commands = new ArrayList<>(square(40).blocks().getFirst().commands());
        commands.add(new Command.Jump(new Point(-70, 0)));
        commands.add(new Command.Jump(new Point(70, 0)));
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(0x204060, "Blue", "", ""), commands)));
    }

    private static StitchPlan strip(double width) {
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(0x204060, "Blue", "", ""),
                List.of(new Command.Stitch(new Point(-width / 2, -10)), new Command.Stitch(new Point(width / 2, -10)),
                        new Command.Stitch(new Point(width / 2, 10)), new Command.Stitch(new Point(-width / 2, 10))))));
    }

    @Test
    void jumpsThatReachOutsideAreSolvedByFitToTheHoop() throws IOException {
        open(wideWay());

        assertThat(outside().message())
                .contains("40.0 × 40.0 mm", "where nothing is sewn", "choose Fit to the hoop")
                .doesNotContain("can't be sewn");
    }

    @Test
    void aLongDesignIsSentToTurnItFirstWhenThatHelps() throws IOException {
        open(strip(600));

        assertThat(outside().message()).contains("type 45 into Angle", "Fit to the hoop")
                .doesNotContain("can't be sewn");
    }

    @Test
    void onlyADesignThatNothingHereMakesSmallEnoughCantBeSewn() throws IOException {
        open(strip(900));

        assertThat(outside().message()).contains("can't be sewn").doesNotContain("Fit to the hoop");
    }

    @Test
    void besideOtherDesignsOneThatCantBeShrunkIsNotSentToTheButtonThatIsOff() throws IOException {
        open(strip(900), square(30));

        assertThat(outside().message())
                .contains("Too large even for Fit to the hoop: a.pes", "Take such a design out")
                .doesNotContain("choose Fit to the hoop");
    }
}
