// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.arrange;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.FileBytes;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.SourceFile;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.rules.HoopFit;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

class OutlineTest {
    @Property
    void theAreaIsThatOfThePlanThatTheChainMakes(@ForAll long seed, @ForAll("transforms") Transform transform) {
        StitchPlan source = Designs.plan(seed);
        Outline outline = Outline.of(source).orElseThrow();
        StitchPlan made = made(source, transform);

        HoopFit.Area sewn = HoopFit.sewn(made).orElseThrow();
        assertThat(outline.bounds(transform)).isEqualTo(new Bounds(sewn.minX() / 10.0, sewn.minY() / 10.0,
                sewn.maxX() / 10.0, sewn.maxY() / 10.0));
    }

    @Property
    void insideTheFieldMeansThatTheWrittenDesignIsInside(@ForAll long seed, @ForAll("transforms") Transform transform,
            @ForAll("sizes") int width, @ForAll("sizes") int height) {
        StitchPlan source = Designs.plan(seed);
        Outline outline = Outline.of(source).orElseThrow();
        var machine = MachineProfiles.load("brother-se700");
        Field field = Field.of(machine);
        Transform near = Align.center(List.of(new Placed(outline, transform)), field).getFirst()
                .movedBy((width - 50) / 10.0, (height - 50) / 10.0);

        assertThat(outline.inside(near, field)).isEqualTo(HoopFit.inside(made(source, near), machine));
    }

    @Example
    void aPointOnTheDesignIsFoundAlsoWhenItIsTurned() {
        Placed design = Designs.rectangle(20, 10);
        Transform turned = design.transform().turnedTo(90);

        assertThat(design.outline().contains(turned, new Point(10, 14), 0)).isTrue();
        assertThat(design.outline().contains(turned, new Point(18, 5), 0)).isFalse();
        assertThat(design.outline().contains(turned, new Point(15.5, 5), 1)).isTrue();
    }

    @Example
    void aDesignThatSewsNothingHasNoOutline() {
        assertThat(Outline.of(new StitchPlan(List.of()))).isEmpty();
    }

    @Example
    void aDesignOfAHundredThousandStitchesIsAskedQuickly() {
        Random random = new Random(1);
        List<Command> commands = new ArrayList<>();
        for (int i = 0; i < 100_000; i++) {
            double angle = random.nextDouble() * 2 * Math.PI;
            double radius = 400 * Math.sqrt(random.nextDouble());
            commands.add(new Command.Stitch(new Point(Math.round(radius * Math.cos(angle)) / 10.0,
                    Math.round(radius * Math.sin(angle)) / 10.0)));
        }
        Outline outline = Outline.of(new StitchPlan(List.of(
                new StitchBlock(new ThreadColor(0, "Black", "", ""), commands)))).orElseThrow();

        assertThat(outline.hull(Transform.IDENTITY).size()).isLessThan(500);
    }

    @Provide
    Arbitrary<Transform> transforms() {
        return Designs.transforms();
    }

    @Provide
    Arbitrary<Integer> sizes() {
        return net.jqwik.api.Arbitraries.integers().between(0, 100);
    }

    private static StitchPlan made(StitchPlan source, Transform transform) {
        Document document = Document.EMPTY.add(new SourceFile("a.pes", "pes", FileBytes.of(new byte[0]), List.of()),
                source);
        ImportedDesign design = (ImportedDesign) document.objects().getFirst();
        return PlanChain.run(document.with(design.withTransform(transform))).plan();
    }
}
