// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import static org.assertj.core.api.Assertions.assertThatCode;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.LengthText;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;

/** No design that passes the check is ever turned away because its file reads back differently. */
class PrepareProperties {
    private static final MachineProfile MACHINE = MachineProfiles.load(MachineProfiles.DEFAULT_ID);

    @Property(tries = 3000)
    void everyPlanInTheFieldReadsBackTheSame(@ForAll("plans") StitchPlan plan) {
        assertThatCode(() -> {
            DesignFiles.prepare(plan, new PesCodec(), "rose", MACHINE, LengthText.MILLIMETERS);
            DesignFiles.prepare(plan, new DstCodec(), "rose", MACHINE, LengthText.MILLIMETERS);
        }).doesNotThrowAnyException();
    }

    @Provide
    Arbitrary<StitchPlan> plans() {
        Arbitrary<ThreadColor> threads = Arbitraries.integers().between(0, 0xFFFFFF)
                .map(rgb -> new ThreadColor(rgb, "", "", ""));
        Arbitrary<Double> near = Arbitraries.doubles().between(-4, 4).ofScale(3);
        Arbitrary<Double> far = Arbitraries.doubles().between(-50, 50).ofScale(3);
        Arbitrary<Double> coordinate = Arbitraries.frequencyOf(Tuple.of(3, near), Tuple.of(1, far));
        Arbitrary<Point> points = Combinators.combine(coordinate, coordinate).as(Point::new);
        Arbitrary<Command> commands = Arbitraries.frequencyOf(
                Tuple.of(8, points.map(Command.Stitch::new)),
                Tuple.of(3, points.map(Command.Jump::new)),
                Tuple.of(2, Arbitraries.create(Command.Trim::new)));
        return Combinators.combine(threads, commands.list().ofMaxSize(40)).as(StitchBlock::new)
                .list().ofMinSize(1).ofMaxSize(8).map(StitchPlan::new)
                .filter(plan -> plan.stitchCount() > 0);
    }
}
