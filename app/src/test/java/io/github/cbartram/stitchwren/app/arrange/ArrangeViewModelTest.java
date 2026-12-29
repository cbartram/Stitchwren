// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import static io.github.cbartram.stitchwren.app.arrange.TestDesigns.block;
import static io.github.cbartram.stitchwren.app.arrange.TestDesigns.ids;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import io.github.cbartram.stitchwren.app.arrange.ArrangeViewModel.Action;
import io.github.cbartram.stitchwren.app.arrange.ArrangeViewModel.Measure;
import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.LengthUnit;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.model.ThreadOrderViewModel;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.arrange.Density;
import io.github.cbartram.stitchwren.engine.arrange.Reference;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.engine.document.DesignObject;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Severity;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ArrangeViewModelTest {
    private DesignViewModel designs;
    private MachineViewModel machines;
    private ArrangeViewModel arrange;

    private void open(double... sizes) {
        var plans = new io.github.cbartram.stitchwren.core.StitchPlan[sizes.length / 2];
        for (int i = 0; i < plans.length; i++) {
            plans[i] = block(sizes[2 * i], sizes[2 * i + 1]);
        }
        designs = TestDesigns.open(plans);
        machines = new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID));
        arrange = new ArrangeViewModel(designs, new Outlines(designs, Runnable::run, Runnable::run), machines,
                new ThreadOrderViewModel(designs, Runnable::run, Runnable::run));
    }

    private ObjectId pick(int number) {
        ObjectId id = ids(designs).get(number);
        designs.pickDesigns(List.of(id));
        return id;
    }

    private Transform transform(int number) {
        return designs.documentProperty().get().objects().get(number).transform();
    }

    private String shown(Measure measure) {
        return arrange.panel().values().get(measure);
    }

    private void type(Measure measure, String text) {
        arrange.type(measure, text, designs.pickedDesignsProperty().get());
    }

    @Test
    void aTypedValueIsReadInItsOwnUnitWithACommaOrAPoint() {
        open(20, 10);
        pick(0);

        type(Measure.ACROSS, "12,5");
        assertThat(shown(Measure.ACROSS)).isEqualTo("12.5 mm");
        type(Measure.DOWN, "-1 in");
        assertThat(shown(Measure.DOWN)).isEqualTo("-25.4 mm");

        machines.unitProperty().set(LengthUnit.INCHES);
        assertThat(shown(Measure.DOWN)).isEqualTo("-1.000 in");
        type(Measure.DOWN, "0.5");
        assertThat(transform(0).y()).isCloseTo(12.7, within(0.001));
        type(Measure.DOWN, "10 mm");
        assertThat(transform(0).y()).isCloseTo(10, within(0.001));
    }

    @Test
    void nonsenseAndTheShownTextChangeNothing() {
        open(20, 10);
        pick(0);
        String undo = designs.undoNameProperty().get();

        for (String text : List.of("", "a", "1,000.5", "1 000", "NaN", "Infinity", "1e3", "12 km", "5°", "--2")) {
            type(Measure.ACROSS, text);
            type(Measure.WIDTH, text);
        }
        type(Measure.WIDTH, "0");
        type(Measure.HEIGHT, "-5");
        type(Measure.ANGLE, "5 mm");
        type(Measure.ACROSS, shown(Measure.ACROSS));

        assertThat(transform(0)).isEqualTo(Transform.IDENTITY);
        assertThat(designs.undoNameProperty().get()).isEqualTo(undo);
    }

    @Test
    void eachValueIsOneStepAndTheHeightFollowsTheWidth() {
        open(20, 10);
        pick(0);

        type(Measure.WIDTH, "30");

        assertThat(shown(Measure.WIDTH)).isEqualTo("30.0 mm");
        assertThat(shown(Measure.HEIGHT)).isEqualTo("15.0 mm");
        assertThat(designs.undoNameProperty().get()).isEqualTo("Resize design");
        designs.undo();
        assertThat(transform(0)).isEqualTo(Transform.IDENTITY);
    }

    @Test
    void aTypedPositionMeansTheChosenPointAndStepsAreSmall() {
        open(20, 10);
        pick(0);
        arrange.setReference(Reference.TOP_LEFT);

        type(Measure.ACROSS, "0");
        assertThat(transform(0).x()).isCloseTo(10, within(0.001));
        arrange.step(Measure.ACROSS, shown(Measure.ACROSS), 1, false, designs.pickedDesignsProperty().get());
        assertThat(shown(Measure.ACROSS)).isEqualTo("0.1 mm");
        arrange.step(Measure.ANGLE, shown(Measure.ANGLE), -1, true, designs.pickedDesignsProperty().get());
        assertThat(shown(Measure.ANGLE)).isEqualTo("350°");
    }

    @Test
    void aValueGoesToTheDesignThatItWasTypedFor() {
        open(20, 10, 10, 10);
        ObjectId first = pick(0);
        pick(1);

        arrange.type(Measure.ACROSS, "7", Set.of(first));

        assertThat(transform(0).x()).isCloseTo(7, within(0.001));
        assertThat(transform(1)).isEqualTo(designs.documentProperty().get().objects().get(1).transform());
    }

    @Test
    void severalDesignsHaveOnlyAPlaceAndMoveTogether() {
        open(20, 10, 10, 10);
        designs.pickDesigns(ids(designs));
        double between = transform(1).x() - transform(0).x();

        assertThat(arrange.panel().values()).containsOnlyKeys(Measure.ACROSS, Measure.DOWN);
        assertThat(arrange.panel().title()).isEqualTo("2 designs");
        assertThat(arrange.panel().against()).isEqualTo("Line up with each other");
        type(Measure.ACROSS, "5");
        type(Measure.WIDTH, "90");

        assertThat(transform(1).x() - transform(0).x()).isCloseTo(between, within(0.001));
        assertThat(transform(0).scale()).isEqualTo(1);
    }

    @Test
    void buttonsAreOffWithAReason() {
        open(20, 10);
        assertThat(arrange.panel().off()).containsEntry(Action.TURN, "Pick a design first.");
        pick(0);
        assertThat(arrange.panel().off())
                .containsEntry(Action.CENTER, "It is in the middle already.")
                .containsEntry(Action.SPACE_ACROSS, "Pick at least three designs.")
                .containsEntry(Action.FIRST, "There is only one design.")
                .doesNotContainKeys(Action.TURN, Action.LEFT, Action.FIT, Action.DUPLICATE);
        assertThat(arrange.panel().against()).isEqualTo("Line up in the sewing field");

        arrange.run(Action.LEFT);

        assertThat(arrange.panel().off()).containsEntry(Action.LEFT, "It is lined up already.")
                .doesNotContainKey(Action.CENTER);
    }

    @Test
    void everyButtonChangesInOneStepThatCanBeUndone() {
        open(20, 10, 10, 6, 8, 8);
        for (Action action : List.of(Action.TURN, Action.MIRROR_ACROSS, Action.MIRROR_DOWN, Action.FIT,
                Action.LEFT, Action.TOP, Action.DUPLICATE, Action.TAKE_OUT, Action.FIRST)) {
            designs.pickDesigns(List.of(ids(designs).get(1), ids(designs).get(2)));
            var before = designs.documentProperty().get();

            arrange.run(action);

            assertThat(designs.documentProperty().get()).as(action.name()).isNotEqualTo(before);
            designs.undo();
            assertThat(designs.documentProperty().get()).as(action.name()).isEqualTo(before);
        }
    }

    @Test
    void aCopyGoesBesideItsDesignAndIsPicked() {
        open(20, 10);
        pick(0);

        arrange.run(Action.DUPLICATE);

        assertThat(designs.documentProperty().get().objects()).hasSize(2);
        assertThat(transform(1)).isNotEqualTo(transform(0));
        assertThat(designs.pickedDesignsProperty().get()).containsExactly(ids(designs).get(1));
    }

    @Test
    void theOrderChangesInOneStep() {
        open(20, 10, 10, 6, 8, 8, 6, 6);
        List<ObjectId> was = ids(designs);

        designs.pickDesigns(List.of(was.get(1), was.get(3)));
        arrange.run(Action.EARLIER);
        assertThat(ids(designs)).containsExactly(was.get(1), was.get(0), was.get(3), was.get(2));
        designs.undo();
        arrange.run(Action.LATER);
        assertThat(ids(designs)).containsExactly(was.get(0), was.get(2), was.get(1), was.get(3));
        designs.undo();
        arrange.moveTo(Set.of(was.get(0)), 3);
        assertThat(ids(designs)).containsExactly(was.get(1), was.get(2), was.get(0), was.get(3));
        designs.undo();
        assertThat(ids(designs)).isEqualTo(was);
    }

    @Test
    void aScaledDesignSaysSoAndIsAWarningOfTheCheck() {
        open(20, 10);
        pick(0);
        DesignFactsViewModel facts = new DesignFactsViewModel(designs, machines, Runnable::run, Runnable::run);

        type(Measure.WIDTH, "19");
        assertThat(arrange.panel().scale()).isEqualTo("Scaled to 95 %. Stitches lie 5 % closer together.");
        assertThat(facts.findingsProperty().get()).extracting(Finding::code).doesNotContain("DENSITY");

        type(Measure.WIDTH, "17");
        assertThat(arrange.panel().level()).isEqualTo(Density.Level.WARNING);
        assertThat(facts.findingsProperty().get()).filteredOn(finding -> finding.code().equals("DENSITY"))
                .singleElement().satisfies(finding -> {
                    assertThat(finding.severity()).isEqualTo(Severity.WARNING);
                    assertThat(finding.message()).startsWith("The design is scaled to 85 %.");
                });

        type(Measure.WIDTH, "30");
        assertThat(arrange.panel().scale()).contains("further apart", "Gaps");
        assertThat(arrange.panel().level()).isEqualTo(Density.Level.STRONG_WARNING);
    }

    @Test
    void theOtherDesignsStayWhereTheyAreShownWhenAFitFixGoes() {
        open(20, 10, 10, 10);
        pick(1);
        // Far outside, so that the fix has something to do.
        type(Measure.ACROSS, "55");
        DesignFactsViewModel facts = new DesignFactsViewModel(designs, machines, Runnable::run, Runnable::run);
        Finding outside = facts.findingsProperty().get().stream()
                .filter(finding -> finding.fix().filter(fix -> fix.change() instanceof Correction.FitInField).isPresent())
                .findFirst().orElseThrow();
        designs.applyFix(outside, designs.planProperty().get());
        pick(0);
        String across = shown(Measure.ACROSS);

        for (Action action : List.of(Action.DUPLICATE, Action.TAKE_OUT)) {
            pick(1);
            arrange.run(action);
            pick(0);
            assertThat(shown(Measure.ACROSS)).as(action.name()).isEqualTo(across);
            designs.undo();
        }
        designs.add(TestDesigns.files(1), arrange.placement());
        pick(0);
        assertThat(shown(Measure.ACROSS)).isEqualTo(across);
    }

    @Test
    void unitsAreReadInTheirCommonForms() {
        for (String text : List.of("12 cm", "12 CM", "120 MM", "4.7244\"", "4.7244''", "4.7244\u201D",
                "4.7244\u201C", "4.7244\u2033", "4.7244\u2019\u2019", "4.7244 IN", "120\u00A0mm", "12\u202Fcm")) {
            assertThat(TypedText.length(text, LengthUnit.MILLIMETERS).orElse(0)).as(text)
                    .isCloseTo(120, within(0.01));
        }
        assertThat(TypedText.length("1,000", LengthUnit.MILLIMETERS)).hasValue(1);
        assertThat(TypedText.length("5'", LengthUnit.MILLIMETERS)).isEmpty();
    }

    @Test
    void aCopyWaitsUntilEveryShapeIsKnown() {
        var work = new java.util.ArrayDeque<Runnable>();
        designs = TestDesigns.open(block(20, 10), block(20, 10));
        machines = new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID));
        arrange = new ArrangeViewModel(designs, new Outlines(designs, work::add, Runnable::run), machines,
                new ThreadOrderViewModel(designs, Runnable::run, Runnable::run));
        designs.pickDesigns(ids(designs));
        // One of the two is measured, the other one isn't yet.
        work.removeFirst().run();
        var before = designs.documentProperty().get();

        assertThat(arrange.panel().off()).containsEntry(Action.DUPLICATE, "Still measuring the design.")
                .containsEntry(Action.FIT, "Still measuring the design.");
        arrange.run(Action.DUPLICATE);
        assertThat(designs.documentProperty().get()).isEqualTo(before);

        while (!work.isEmpty()) {
            work.removeFirst().run();
        }
        arrange.run(Action.DUPLICATE);
        // The two that are there lie on each other, as their files have them. No copy lies on either, or on the other.
        List<Transform> all = designs.documentProperty().get().objects().stream()
                .map(DesignObject::transform).toList();
        assertThat(all).hasSize(4);
        assertThat(all.subList(2, 4)).doesNotContain(Transform.IDENTITY).doesNotHaveDuplicates();
    }

    @Test
    void theLineAboutTheSizeAndTheCheckAgree() {
        open(20, 10, 20, 10);
        DesignFactsViewModel facts = new DesignFactsViewModel(designs, machines, Runnable::run, Runnable::run);
        var ids = ids(designs);

        designs.transform("Resize", Map.of(ids.get(0), transform(0).scaledTo(0.899999)));
        designs.pickDesigns(List.of(ids.get(0)));
        assertThat(arrange.panel().level()).isEqualTo(Density.Level.FINE);
        assertThat(facts.findingsProperty().get()).extracting(Finding::code).doesNotContain("DENSITY");

        // The one that changed more is fine, and the other one is not.
        designs.transform("Resize", Map.of(ids.get(0), transform(0).scaledTo(0.9),
                ids.get(1), transform(1).scaledTo(1.11)));
        designs.pickDesigns(ids);
        assertThat(arrange.panel().scale()).startsWith("Most changed: scaled to 111 %.");
        assertThat(arrange.panel().level()).isEqualTo(Density.Level.WARNING);
        assertThat(facts.findingsProperty().get()).filteredOn(finding -> finding.code().equals("DENSITY"))
                .singleElement().satisfies(finding -> assertThat(finding.message()).contains("111 %"));
    }

    @Test
    void addedDesignsFindRoomAndArePicked() {
        open(20, 10);

        designs.add(TestDesigns.files(1), arrange.placement());

        assertThat(designs.documentProperty().get().objects()).extracting(DesignObject::transform)
                .last().isNotEqualTo(Transform.IDENTITY);
        assertThat(designs.pickedDesignsProperty().get()).containsExactly(ids(designs).get(1));
        assertThat(designs.addedProperty().get()).isEqualTo(1);
    }
}
