// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import static io.github.cbartram.stitchwren.app.arrange.TestDesigns.block;
import static io.github.cbartram.stitchwren.app.arrange.TestDesigns.ids;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PickingTest {
    /** A square ring of stitches, with nothing in the middle. */
    private static StitchPlan ring() {
        List<Command> commands = List.of(new Command.Jump(new Point(-20, -20)), new Command.Stitch(new Point(20, -20)),
                new Command.Stitch(new Point(20, 20)), new Command.Stitch(new Point(-20, 20)),
                new Command.Stitch(new Point(-20, -20)));
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(0, "Black", "", ""), commands)));
    }

    private static List<ObjectId> under(DesignViewModel designs, double x, double y) {
        Outlines outlines = new Outlines(designs, Runnable::run, Runnable::run);
        return Picking.under(outlines.arrangement().items(), designs.documentProperty().get(), new Point(x, y), 0.4);
    }

    @Test
    void aDesignWithAStitchAtThePointComesBeforeOneThatOnlySurroundsIt() {
        DesignViewModel designs = TestDesigns.open(block(10, 10), ring());
        List<ObjectId> ids = ids(designs);

        assertThat(under(designs, 0, 0)).containsExactly(ids.get(0), ids.get(1));
        assertThat(under(designs, 20, 0)).containsExactly(ids.get(1));
        assertThat(under(designs, 30, 0)).isEmpty();
    }

    @Test
    void ofSeveralWithAStitchThereTheOneThatIsSewnLastComesFirst() {
        DesignViewModel designs = TestDesigns.open(block(10, 10), block(10, 10));
        List<ObjectId> ids = ids(designs);

        assertThat(under(designs, 1, 1)).containsExactly(ids.get(1), ids.get(0));
    }

    @Test
    void theStitchesAreLookedForWhereTheTransformPutThem() {
        DesignViewModel designs = TestDesigns.open(ring(), block(2, 2));
        List<ObjectId> ids = ids(designs);
        // The ring is halved, turned by a half turn, mirrored and moved, so its left side is at x = 20.
        designs.transform("Place", Map.of(ids.get(0), new Transform(30_000, 0, 180_000, true, 0.5),
                ids.get(1), new Transform(20_000, 0, 0, false, 1)));

        assertThat(under(designs, 20, 0)).containsExactly(ids.get(1), ids.get(0));
        assertThat(under(designs, 40, 5)).containsExactly(ids.get(0));
    }
}
