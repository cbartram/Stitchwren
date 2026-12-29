// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import static io.github.cbartram.stitchwren.app.arrange.TestDesigns.block;
import static io.github.cbartram.stitchwren.app.arrange.TestDesigns.ids;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.arrange.Field;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class OutlinesTest {
    private final Queue<Runnable> work = new ArrayDeque<>();

    private Outlines outlines(DesignViewModel designs) {
        return new Outlines(designs, work::add, Runnable::run);
    }

    private void finish() {
        while (!work.isEmpty()) {
            work.remove().run();
        }
    }

    @Test
    void publishesTheDesignsInSewingOrderAndSaysWhichWait() {
        DesignViewModel designs = TestDesigns.open(block(10, 10), block(20, 6));
        List<ObjectId> ids = ids(designs);
        Outlines outlines = outlines(designs);

        assertThat(outlines.arrangement().items()).isEmpty();
        assertThat(outlines.arrangement().waiting()).containsExactlyElementsOf(ids);
        assertThat(work).hasSize(1);
        work.remove().run();
        assertThat(outlines.arrangement().waiting()).containsExactly(ids.get(1));
        assertThat(outlines.arrangement().ready(Set.of(ids.get(0)))).isTrue();
        assertThat(outlines.arrangement().ready(Set.copyOf(ids))).isFalse();
        finish();
        assertThat(outlines.arrangement().items()).extracting(Outlines.Item::id).containsExactlyElementsOf(ids);
        assertThat(outlines.arrangement().of(ids.get(1)).orElseThrow().bounds().width()).isCloseTo(20, within(0.11));

        designs.moveInOrder(ids.get(1), 0);
        assertThat(outlines.arrangement().items()).extracting(Outlines.Item::id)
                .containsExactly(ids.get(1), ids.get(0));
        assertThat(work).isEmpty();
    }

    @Test
    void copiesShareTheOutline() {
        DesignViewModel designs = TestDesigns.open(block(10, 10));
        Outlines outlines = outlines(designs);
        finish();

        designs.copy(ids(designs));

        List<Outlines.Item> items = outlines.arrangement().items();
        assertThat(items).hasSize(2);
        assertThat(items.get(0).placed().outline()).isSameAs(items.get(1).placed().outline());
        assertThat(work).isEmpty();
    }

    @Test
    void anOutlineStaysWhileUndoCanBringTheDesignBack() {
        DesignViewModel designs = TestDesigns.open(block(10, 10), block(20, 6));
        Outlines outlines = outlines(designs);
        finish();

        designs.takeOut(List.of(ids(designs).get(1)));
        System.gc();
        designs.undo();

        assertThat(work).isEmpty();
        assertThat(outlines.arrangement().items()).hasSize(2);
    }

    @Test
    void anOutlineGoesWhenNothingCanBringTheDesignBack() throws InterruptedException {
        DesignViewModel designs = TestDesigns.open(block(10, 10), block(20, 6));
        Outlines outlines = outlines(designs);
        finish();
        assertThat(outlines.size()).isEqualTo(2);

        // The second design came by a step, and a new step takes away the redo that would bring it back.
        designs.undo();
        designs.transform("Move", Map.of(ids(designs).getFirst(), new Transform(1_000, 0, 0, false, 1)));
        for (int tries = 0; tries < 200 && outlines.size() > 1; tries++) {
            System.gc();
            Thread.sleep(5);
        }

        assertThat(outlines.size()).isEqualTo(1);
    }

    @Test
    void aFittedLayoutIsWhereItIsShownAndAChangeKeepsTheOtherDesignsThere() {
        DesignViewModel designs = TestDesigns.open(block(10, 10), block(20, 6));
        List<ObjectId> ids = ids(designs);
        Outlines outlines = outlines(designs);
        finish();
        designs.transform("Move", Map.of(ids.get(0), new Transform(150_000, 0, 0, false, 1),
                ids.get(1), new Transform(130_000, 20_000, 0, false, 1)));
        assertThat(designs.beginGesture("Fit").change(designs.documentProperty().get()
                .withFixes(List.of(new Correction.FitInField(200, 300, false))))).isTrue();

        Outlines.Arrangement fitted = outlines.arrangement();
        Bounds shown = designs.planProperty().get().bounds().orElseThrow();
        double left = fitted.items().stream().mapToDouble(item -> item.placed().bounds().minX()).min().orElseThrow();
        assertThat(left).isCloseTo(shown.minX(), within(0.11));
        assertThat(fitted.refit()).containsOnlyKeys(ids.get(0), ids.get(1));

        Transform moved = fitted.of(ids.get(0)).orElseThrow().transform().movedBy(5, 0);
        Bounds other = fitted.of(ids.get(1)).orElseThrow().bounds();
        designs.transform("Move", fitted.keeping(Map.of(ids.get(0), moved)));

        assertThat(designs.documentProperty().get().fixes()).isEmpty();
        Bounds after = outlines.arrangement().of(ids.get(1)).orElseThrow().bounds();
        assertThat(after.minX()).isCloseTo(other.minX(), within(0.11));
        assertThat(after.minY()).isCloseTo(other.minY(), within(0.11));
        assertThat(outlines.arrangement().refit()).isEmpty();
    }

    private static final Field FIELD = new Field(100, 100);

    private static void fit(DesignViewModel designs) {
        assertThat(designs.beginGesture("Fit").change(designs.documentProperty().get()
                .withFixes(List.of(new Correction.FitInField(100, 100, true))))).isTrue();
    }

    @Test
    void aShrinkByLessThanAStepOfTheFileStaysWhenAnotherDesignMoves() {
        DesignViewModel designs = TestDesigns.open(block(80, 20), block(10, 10));
        List<ObjectId> ids = ids(designs);
        Outlines outlines = new Outlines(designs, Runnable::run, Runnable::run);
        designs.transform("Place", Map.of(ids.get(0), new Transform(0, 0, 0, false, 1.25125),
                ids.get(1), new Transform(0, 30_000, 0, false, 1)));
        fit(designs);

        assertThat(outlines.arrangement().of(ids.get(0)).orElseThrow().transform().scale())
                .isCloseTo(1.25, within(2e-6));
        Transform moved = outlines.arrangement().of(ids.get(1)).orElseThrow().transform().movedBy(0, 1);
        designs.transform("Move", outlines.arrangement().keeping(Map.of(ids.get(1), moved)));

        Bounds wide = outlines.arrangement().of(ids.get(0)).orElseThrow().bounds();
        assertThat(wide.width()).isCloseTo(100, within(1e-9));
        assertThat(outlines.arrangement().of(ids.get(0)).orElseThrow().inside(FIELD)).isTrue();
    }

    @Test
    void whateverIsFittedTheDesignsThatAreNotChangedStayInsideOfTheField() {
        Random random = new Random(22);
        for (int round = 0; round < 40; round++) {
            DesignViewModel designs = TestDesigns.open(
                    block(random.nextInt(50, 900) / 10.0, random.nextInt(10, 400) / 10.0),
                    block(random.nextInt(50, 300) / 10.0, random.nextInt(50, 300) / 10.0),
                    block(random.nextInt(50, 300) / 10.0, random.nextInt(50, 300) / 10.0));
            List<ObjectId> ids = ids(designs);
            Outlines outlines = new Outlines(designs, Runnable::run, Runnable::run);
            for (int layout = 0; layout < 25; layout++) {
                Map<ObjectId, Transform> places = new LinkedHashMap<>();
                for (ObjectId id : ids) {
                    int degrees = random.nextBoolean() ? 0 : random.nextInt(360_000);
                    places.put(id, new Transform(random.nextInt(-30_000, 30_000), random.nextInt(-30_000, 30_000),
                            degrees, random.nextBoolean(), 1 + random.nextInt(-3_000, 3_000) / 1e6));
                }
                designs.transform("Place", places);
                fit(designs);
                if (!inside(designs.planProperty().get())) {
                    continue;
                }
                ObjectId changed = ids.get(random.nextInt(ids.size()));
                Transform next = outlines.arrangement().of(changed).orElseThrow().transform()
                        .movedBy(random.nextInt(-20, 20) / 10.0, random.nextInt(-20, 20) / 10.0);
                designs.transform("Move", outlines.arrangement().keeping(Map.of(changed, next)));

                for (ObjectId id : ids) {
                    if (!id.equals(changed)) {
                        assertThat(outlines.arrangement().of(id).orElseThrow().inside(FIELD))
                                .as("round %d, layout %d", round, layout).isTrue();
                    }
                }
            }
        }
    }

    private static boolean inside(StitchPlan plan) {
        return plan.blocks().stream()
                .flatMap(block -> block.commands().stream())
                .allMatch(command -> {
                    Point to = switch (command) {
                        case Command.Stitch(Point at) -> at;
                        case Command.Jump(Point at) -> at;
                        case Command.Trim _ -> Point.ORIGIN;
                    };
                    return Math.abs(Math.rint(to.x() * 10)) <= 500 && Math.abs(Math.rint(to.y() * 10)) <= 500;
                });
    }
}

