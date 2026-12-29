// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import static io.github.cbartram.stitchwren.app.arrange.TestDesigns.ids;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.model.ThreadOrderViewModel;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Fix;
import io.github.cbartram.stitchwren.engine.validate.Severity;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Designs that are so large that their plan is worked out in the background, after "fit into the field". */
class FitFixWaitTest {
    private final ArrayDeque<Runnable> work = new ArrayDeque<>();

    private static StitchPlan large() {
        List<Command> commands = new ArrayList<>();
        commands.add(new Command.Jump(new Point(-10, -10)));
        for (int i = 0; i < 30_000; i++) {
            commands.add(new Command.Stitch(new Point(i % 2 == 0 ? -10 : 10, -10 + i % 200 * 0.1)));
        }
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(0x204060, "Blue", "", ""), commands)));
    }

    private void finish() {
        while (!work.isEmpty()) {
            work.removeFirst().run();
        }
    }

    /** Where the first stitch of the first design is sewn. */
    private static Point firstStitch(DesignViewModel designs) {
        return designs.planProperty().get().blocks().getFirst().commands().stream()
                .filter(Command.Stitch.class::isInstance).map(command -> ((Command.Stitch) command).to())
                .findFirst().orElseThrow();
    }

    @Test
    void nothingJumpsWhenTheLayoutChangesRightAfterTheFix() {
        DesignViewModel designs = new DesignViewModel(_ -> new DecodedDesign(large(), "", List.of()), work::add,
                Runnable::run);
        // Its background never runs, as while it is still busy with other designs.
        Outlines outlines = new Outlines(designs, _ -> { }, Runnable::run);
        MachineViewModel machines = new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID));
        ArrangeViewModel arrange = new ArrangeViewModel(designs, outlines, machines,
                new ThreadOrderViewModel(designs, Runnable::run, Runnable::run));
        List<java.nio.file.Path> files = TestDesigns.files(3);
        designs.open(files.get(0));
        finish();
        designs.add(List.of(files.get(1)));
        finish();
        ObjectId second = ids(designs).get(1);
        designs.transform("Place", Map.of(second, new Transform(60_000, 0, 0, false, 1)));
        finish();
        Fix fix = Fix.of(new Correction.FitInField(100, 100, false));
        designs.applyFix(new Finding(Severity.ERROR, "OUTSIDE_FIELD", "Outside", Optional.of(fix)),
                designs.planProperty().get());

        assertThat(designs.planIsCurrent()).isTrue();
        Point shown = firstStitch(designs);
        assertThat(shown.x()).isLessThan(-25);

        designs.takeOut(List.of(second));
        finish();
        assertThat(firstStitch(designs)).isEqualTo(shown);
        designs.undo();
        finish();

        designs.copy(List.of(second));
        finish();
        assertThat(designs.documentProperty().get().objects()).hasSize(3);
        assertThat(firstStitch(designs)).isEqualTo(shown);
        designs.undo();
        finish();

        designs.add(List.of(files.get(2)), arrange.placement());
        finish();
        assertThat(designs.documentProperty().get().objects()).hasSize(3);
        assertThat(firstStitch(designs)).isEqualTo(shown);
    }
}
