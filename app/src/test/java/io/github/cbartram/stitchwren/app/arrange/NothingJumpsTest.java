// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.arrange.ArrangeViewModel.Action;
import io.github.cbartram.stitchwren.app.arrange.ArrangeViewModel.Measure;
import io.github.cbartram.stitchwren.app.hoop.HoopView;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.model.ThreadOrderViewModel;
import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.document.BlockRef;
import io.github.cbartram.stitchwren.engine.document.DesignObject;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.Stitched;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Fix;
import io.github.cbartram.stitchwren.engine.validate.Severity;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Test;

/**
 * No change moves a design that it isn't about, whether the plan has arrived or not and whatever fix was applied, and
 * the frames are always where the designs are sewn. The designs are so large that plans are worked out in the
 * background, which the test runs when it likes.
 */
class NothingJumpsTest {
    /** Shrinking to fit rounds the scale, which can put a design up to 0.17 mm beside its place. */
    private static final double NEAR_MM = 0.2;
    private static final HoopView VIEW = new HoopView(0, 0, 10);

    private final ArrayDeque<Runnable> work = new ArrayDeque<>();
    private final List<Path> files = TestDesigns.files(3);
    private DesignViewModel designs;
    private Outlines outlines;
    private ArrangeViewModel arrange;
    private Arranger arranger;

    /** 12,000 stitches in a square of 20 mm, each file in a color of its own. */
    private static StitchPlan square(int color) {
        List<Command> commands = new ArrayList<>();
        commands.add(new Command.Jump(new Point(-10, -10)));
        for (int i = 0; i < 12_000; i++) {
            commands.add(new Command.Stitch(new Point(i % 2 == 0 ? -10 : 10, -10 + i % 201 * 0.1)));
        }
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(color, "Color", "", ""), commands)));
    }

    private void open() {
        work.clear();
        designs = new DesignViewModel(path -> {
            int number = path.getFileName().toString().charAt("design-".length()) - '0';
            return new DecodedDesign(square(0x102030 * (number + 1)), "", List.of());
        }, work::add, Runnable::run);
        outlines = new Outlines(designs, work::add, Runnable::run);
        MachineViewModel machines = new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID));
        arrange = new ArrangeViewModel(designs, outlines, machines,
                new ThreadOrderViewModel(designs, Runnable::run, Runnable::run));
        arranger = new Arranger(designs, outlines, machines);
        designs.open(files.get(0));
        finish();
        designs.add(List.of(files.get(1)));
        finish();
        designs.transform("Place", Map.of(TestDesigns.ids(designs).get(1),
                new Transform(65_000, 0, 0, false, 1)));
        finish();
    }

    private void finish() {
        while (!work.isEmpty()) {
            work.removeFirst().run();
        }
    }

    private void fit(boolean shrinks) {
        Fix fix = Fix.of(new Correction.FitInField(100, 100, shrinks));
        designs.applyFix(new Finding(Severity.ERROR, "OUTSIDE_FIELD", "Outside", Optional.of(fix)),
                designs.planProperty().get());
    }

    /** Where each design of the document is sewn. */
    private static Map<ObjectId, Bounds> sewn(Document document) {
        Stitched stitched = PlanChain.run(document.withFewerThreadChanges(false));
        Map<ObjectId, List<Point>> points = new LinkedHashMap<>();
        for (int block = 0; block < stitched.plan().blocks().size(); block++) {
            for (BlockRef from : stitched.origins().get(block)) {
                for (Command command : stitched.plan().blocks().get(block).commands()) {
                    if (command instanceof Command.Stitch stitch) {
                        points.computeIfAbsent(from.object(), _ -> new ArrayList<>()).add(stitch.to());
                    }
                }
            }
        }
        Map<ObjectId, Bounds> found = new LinkedHashMap<>();
        points.forEach((id, all) -> found.put(id, new Bounds(
                all.stream().mapToDouble(Point::x).min().orElseThrow(),
                all.stream().mapToDouble(Point::y).min().orElseThrow(),
                all.stream().mapToDouble(Point::x).max().orElseThrow(),
                all.stream().mapToDouble(Point::y).max().orElseThrow())));
        return found;
    }

    private static void assertNear(Bounds now, Bounds was, String when) {
        assertThat(Math.max(Math.max(Math.abs(now.minX() - was.minX()), Math.abs(now.minY() - was.minY())),
                Math.max(Math.abs(now.maxX() - was.maxX()), Math.abs(now.maxY() - was.maxY()))))
                .as("%s: %s was %s", when, now, was)
                .isLessThanOrEqualTo(NEAR_MM);
    }

    /** The frames are where the designs are sewn, and while a fix fits the plan it is there at once. */
    private void assertFramed(String when) {
        Document document = designs.documentProperty().get();
        if (document.fixes().stream().anyMatch(Correction.FitInField.class::isInstance)) {
            assertThat(designs.planIsCurrent()).as(when).isTrue();
            assertThat(outlines.arrangement().waiting()).as(when).isEmpty();
        }
        Map<ObjectId, Bounds> sewn = sewn(document);
        for (Outlines.Item item : outlines.arrangement().items()) {
            assertNear(item.placed().bounds(), sewn.get(item.id()), when + ", frame of " + item.id());
        }
    }

    private void arrow(KeyCode key) {
        arranger.key(key, Arranger.Modifiers.NONE);
        arranger.commit();
    }

    @Test
    void aKeyOnTheHoopWhileNothingHasArrivedMovesOnlyThePickedDesign() {
        List<Runnable> before = List.of(
                () -> designs.recolorBlock(0, new ThreadColor(0x00ff00, "Green", "", "")),
                () -> designs.setFewerThreadChanges(true),
                () -> {
                    designs.undo();
                    designs.redo();
                },
                () -> {
                    designs.transform("Turn design", Map.of(TestDesigns.ids(designs).getFirst(),
                            designs.documentProperty().get().objects().getFirst().transform().turnedBy(90)));
                    designs.undo();
                });
        for (int i = 0; i < before.size(); i++) {
            open();
            fit(false);
            finish();
            ObjectId first = TestDesigns.ids(designs).get(0);
            ObjectId second = TestDesigns.ids(designs).get(1);
            designs.pickDesigns(List.of(first));

            before.get(i).run();
            assertFramed("before the key " + i);
            Map<ObjectId, Bounds> shown = sewn(designs.documentProperty().get());
            arrow(KeyCode.DOWN);

            assertNear(sewn(designs.documentProperty().get()).get(second), shown.get(second), "case " + i);
            assertFramed("after the key " + i);
        }
    }

    @Test
    void nothingJumpsInAnyOrderOfChanges() {
        for (int seed = 0; seed < 12; seed++) {
            Random random = new Random(seed);
            open();
            List<String> done = new ArrayList<>();
            for (int step = 0; step < 40; step++) {
                change(random, "seed " + seed + " " + done, done);
            }
        }
    }

    private void change(Random random, String history, List<String> done) {
        List<ObjectId> ids = TestDesigns.ids(designs);
        List<ObjectId> picked = ids.stream().filter(_ -> random.nextInt(3) == 0).toList();
        designs.pickDesigns(picked);
        Map<ObjectId, Bounds> before = sewn(designs.documentProperty().get());
        Set<ObjectId> about = new HashSet<>(designs.pickedDesignsProperty().get());
        // Whether the change is one that moves designs that weren't named, as a fix and the way back from it do.
        boolean wholeLayout = false;
        int what = random.nextInt(14);
        String name = "";
        switch (what) {
            case 0 -> arrow(List.of(KeyCode.UP, KeyCode.DOWN, KeyCode.LEFT, KeyCode.RIGHT).get(random.nextInt(4)));
            case 1 -> {
                if (!before.isEmpty()) {
                    Bounds on = before.values().stream().toList().get(random.nextInt(before.size()));
                    double x = on.center().x() * 10;
                    double y = on.center().y() * 10;
                    arranger.press(x, y, VIEW, Arranger.Button.PRIMARY, false);
                    arranger.drag(x + 30, y - 40, VIEW, Arranger.Modifiers.NONE);
                    arranger.release(x + 30, y - 40, VIEW, Arranger.Modifiers.NONE);
                    about.addAll(designs.pickedDesignsProperty().get());
                }
            }
            case 2 -> arranger.key(KeyCode.DELETE, Arranger.Modifiers.NONE);
            case 3 -> {
                Measure measure = Measure.values()[random.nextInt(Measure.values().length)];
                name = measure.name();
                String text = measure == Measure.ANGLE ? "30" : measure == Measure.ACROSS || measure == Measure.DOWN
                        ? "12" : "18";
                arrange.type(measure, text, designs.pickedDesignsProperty().get());
            }
            case 4 -> {
                Action action = Action.values()[random.nextInt(Action.values().length)];
                name = action.name();
                if (action != Action.PICK_ALL) {
                    arrange.run(action);
                }
            }
            case 5 -> {
                if (ids.size() < 4) {
                    designs.add(List.of(files.get(random.nextInt(3))), arrange.placement());
                }
            }
            case 6 -> {
                if (!ids.isEmpty()) {
                    designs.recolorBlock(0, new ThreadColor(random.nextInt(0xffffff), "Other", "", ""));
                }
            }
            case 7 -> designs.setFewerThreadChanges(!designs.documentProperty().get().fewerThreadChanges());
            case 8 -> {
                designs.undo();
                wholeLayout = true;
            }
            case 9 -> {
                designs.redo();
                wholeLayout = true;
            }
            case 10, 11 -> {
                if (!ids.isEmpty() && designs.planIsCurrent() && designs.planProperty().get() != null) {
                    fit(what == 11);
                    wholeLayout = true;
                }
            }
            case 12 -> {
                if (!ids.isEmpty()) {
                    arrange.moveTo(Set.of(ids.get(random.nextInt(ids.size()))), random.nextInt(ids.size() + 1));
                }
            }
            default -> {
                for (int i = random.nextInt(4); i > 0 && !work.isEmpty(); i--) {
                    work.removeFirst().run();
                }
            }
        }
        done.add(what + name + about);
        String when = history + " then " + what + name + " about " + about;
        if (!wholeLayout) {
            Map<ObjectId, Bounds> after = sewn(designs.documentProperty().get());
            before.forEach((id, was) -> {
                if (!about.contains(id) && after.containsKey(id)) {
                    assertNear(after.get(id), was, when + ", " + id);
                }
            });
        }
        assertFramed(when);
    }
}
