// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import javafx.beans.property.SimpleObjectProperty;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Why the switch for fewer thread changes isn't offered, although designs share a thread. */
class WhyNoFewerChangesTest {
    private static final ThreadColor RED = new ThreadColor(0xC00000, "Red", "", "");
    private static final ThreadColor BLUE = new ThreadColor(0x0000C0, "Blue", "", "");

    @TempDir
    private Path folder;
    private DesignViewModel designs;
    private ThreadOrderViewModel order;

    private void open(StitchPlan first, StitchPlan second) throws IOException {
        Path a = Files.writeString(folder.resolve("a.pes"), "a");
        Path b = Files.writeString(folder.resolve("b.pes"), "b");
        designs = new DesignViewModel(path -> new DecodedDesign(path.equals(a) ? first : second, "", List.of()),
                Runnable::run, Runnable::run);
        order = new ThreadOrderViewModel(designs, Runnable::run, Runnable::run);
        designs.open(a);
        designs.add(List.of(b));
    }

    /** A part of 5 mm, its left edge at x. */
    private static StitchBlock part(ThreadColor thread, double x) {
        return new StitchBlock(thread, List.of(new Command.Jump(new Point(x, 0)), new Command.Stitch(new Point(x, 0)),
                new Command.Stitch(new Point(x + 5, 0)), new Command.Stitch(new Point(x + 5, 5))));
    }

    private void moveSecond(double x) {
        ObjectId id = designs.documentProperty().get().objects().get(1).id();
        designs.transform("Move design", Map.of(id, Transform.IDENTITY.movedTo(x, 0)));
    }

    @Test
    void designsThatLieTooCloseAreToldHowFarApartTheyHaveToBe() throws IOException {
        open(new StitchPlan(List.of(part(RED, -30), part(BLUE, -30))), new StitchPlan(List.of(part(RED, -30))));
        moveSecond(8);

        assertThat(order.wouldSaveProperty().get()).isZero();
        assertThat(order.whyNotProperty().get()).contains("too close together", "more than 6.0 mm apart");

        moveSecond(45);

        assertThat(order.wouldSaveProperty().get()).isEqualTo(1);
        assertThat(order.whyNotProperty().get()).isEmpty();
    }

    @Test
    void anOrderThatDistanceDoesntHelpIsNotBlamedOnTheDistance() throws IOException {
        // Two parts with one thread in a file are a stop on purpose, which no part of another design crosses.
        open(new StitchPlan(List.of(part(BLUE, -30), part(RED, -30), part(RED, -30))),
                new StitchPlan(List.of(part(BLUE, 30))));

        assertThat(order.whyNotProperty().get()).contains("keep their order").doesNotContain("apart");
    }

    @Test
    void designsThatShareNoThreadNeedNoWords() throws IOException {
        open(new StitchPlan(List.of(part(RED, -30))), new StitchPlan(List.of(part(BLUE, 10))));

        assertThat(order.whyNotProperty().get()).isEmpty();
    }

    @Test
    void theDistanceIsInTheUnitOfTheApp() throws IOException {
        SimpleObjectProperty<LengthUnit> unit = new SimpleObjectProperty<>(LengthUnit.MILLIMETERS);
        open(new StitchPlan(List.of(part(RED, -30), part(BLUE, -30))), new StitchPlan(List.of(part(RED, -30))));
        order = new ThreadOrderViewModel(designs, Runnable::run, Runnable::run, unit);
        moveSecond(8);

        unit.set(LengthUnit.INCHES);

        assertThat(order.whyNotProperty().get()).contains("more than 0.236 in apart").doesNotContain("mm");
    }
}
