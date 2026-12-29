// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import static io.github.cbartram.stitchwren.app.arrange.TestDesigns.block;
import static io.github.cbartram.stitchwren.app.arrange.TestDesigns.ids;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.function.UnaryOperator;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.model.ThreadOrderViewModel;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import java.util.List;
import org.junit.jupiter.api.Test;

/** A design that is added where there is no room lies on another one, and the tab "Designs" says so. */
class AddedOnTopTest {
    private DesignViewModel designs;
    private ArrangeViewModel arrange;

    /** Opens the first of two designs of this size and adds the second where the window would. */
    private void add(double size) {
        designs = TestDesigns.open(block(size, size), block(size, size));
        designs.takeOut(List.of(ids(designs).get(1)));
        MachineViewModel machines = new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID));
        arrange = new ArrangeViewModel(designs, new Outlines(designs, Runnable::run, Runnable::run), machines,
                new ThreadOrderViewModel(designs, Runnable::run, Runnable::run));
        designs.add(List.of(TestDesigns.files(2).get(1)), arrange.placement());
    }

    private void moveAdded(double x) {
        ObjectId added = ids(designs).get(1);
        designs.pickDesigns(List.of(added));
        arrange.type(ArrangeViewModel.Measure.ACROSS, Double.toString(x), designs.pickedDesignsProperty().get());
    }

    @Test
    void itSaysWhichLiesOnWhich() {
        add(60);

        assertThat(arrange.panel().onTop().text(java.util.function.UnaryOperator.identity()))
                .isEqualTo("There was no free room, so design-1.pes lies on design-0.pes. Move one of them.");
    }

    @Test
    void theLineStaysWhileTheyOverlapAndGoesWhenTheyNoLongerDo() {
        add(45);
        assertThat(arrange.panel().onTop().text(java.util.function.UnaryOperator.identity())).isNotEmpty();

        moveAdded(5);
        assertThat(arrange.panel().onTop().text(java.util.function.UnaryOperator.identity())).isNotEmpty();

        moveAdded(60);
        assertThat(arrange.panel().onTop().text(java.util.function.UnaryOperator.identity())).isEmpty();
        designs.undo();
        assertThat(arrange.panel().onTop().text(java.util.function.UnaryOperator.identity())).isEmpty();
    }

    @Test
    void itGoesWhenSomethingElseIsDone() {
        add(60);

        designs.pickDesigns(List.of(ids(designs).get(1)));
        arrange.run(ArrangeViewModel.Action.DUPLICATE);
        designs.takeOut(List.of(ids(designs).get(2)));

        assertThat(arrange.panel().onTop().text(java.util.function.UnaryOperator.identity())).isEmpty();
    }

    @Test
    void aDesignThatFoundRoomOrWasLaidOnPurposeIsNotNamed() {
        add(20);
        assertThat(arrange.panel().onTop().text(java.util.function.UnaryOperator.identity())).isEmpty();

        moveAdded(0);

        assertThat(arrange.panel().onTop().text(java.util.function.UnaryOperator.identity())).isEmpty();
    }

    @Test
    void whatAnotherOrderSavesDoesntReadDouble() {
        designs = TestDesigns.open(TestDesigns.block(10, 10), TestDesigns.block(10, 10));
        MachineViewModel machines = new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID));
        arrange = new ArrangeViewModel(designs, new Outlines(designs, Runnable::run, Runnable::run), machines,
                new ThreadOrderViewModel(designs, Runnable::run, Runnable::run));

        moveAdded(30);

        assertThat(arrange.panel().saving()).isEqualTo("Sewing in another order would save 1 thread change.");
    }

    /** Opens a square design and adds the others at once, where the window would. */
    private void addTogether(double... sizes) {
        StitchPlan[] plans = Arrays.stream(sizes).mapToObj(size -> block(size, size)).toArray(StitchPlan[]::new);
        designs = TestDesigns.open(plans);
        designs.takeOut(ids(designs).subList(1, sizes.length));
        MachineViewModel machines = new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID));
        arrange = new ArrangeViewModel(designs, new Outlines(designs, Runnable::run, Runnable::run), machines,
                new ThreadOrderViewModel(designs, Runnable::run, Runnable::run));
        List<Path> files = TestDesigns.files(sizes.length);
        designs.add(files.subList(1, files.size()), arrange.placement());
    }

    private String line() {
        return arrange.panel().onTop().text(UnaryOperator.identity());
    }

    @Test
    void theOneThatFoundNoRoomIsNamedWithAllThatItLiesOn() {
        addTogether(30, 20, 90);

        assertThat(line()).isEqualTo(
                "There was no free room, so design-2.pes lies on design-0.pes and design-1.pes. Move one of them.");
    }

    @Test
    void theLineStaysWhileAnyOfThoseWithoutRoomStillLiesOnADesign() {
        addTogether(90, 90, 90);
        assertThat(line()).contains("design-1.pes lies on design-0.pes");

        moveAdded(200);

        assertThat(line()).contains("design-2.pes lies on design-0.pes.");

        designs.pickDesigns(List.of(ids(designs).get(2)));
        arrange.type(ArrangeViewModel.Measure.ACROSS, "-200", designs.pickedDesignsProperty().get());

        assertThat(line()).isEmpty();
    }
}
