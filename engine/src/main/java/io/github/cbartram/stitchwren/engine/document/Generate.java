// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.document;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

/**
 * The blocks of every object, one object after the other. An object that follows another one, or that is moved, turned,
 * mirrored or scaled, and starts with a stitch gets a jump to that place first. So no thread is sewn across from the
 * object before, or from the middle of the hoop.
 *
 * <p>Machine files hold steps of 0.1 mm. So that no rounding changes the shape of the stitches, an object moves by
 * whole steps, and turns, mirrors and scales around a middle that is on a step.
 */
final class Generate implements PlanStep {
    private static final double STEPS_PER_MM = 10;
    private static final double MICRONS_PER_STEP = 100;

    private final boolean partOfLayout;

    Generate(boolean partOfLayout) {
        this.partOfLayout = partOfLayout;
    }

    @Override
    public Stitched apply(Stitched before, Document document) {
        List<StitchBlock> blocks = new ArrayList<>();
        List<List<BlockRef>> origins = new ArrayList<>();
        for (DesignObject object : document.objects()) {
            switch (object) {
                case ImportedDesign design -> add(design, blocks, origins);
            }
        }
        List<List<Trace>> traces = partOfLayout || Finish.concerns(document) ? traces(blocks, origins) : List.of();
        return new Stitched(new StitchPlan(blocks), origins, traces, Finishing.NONE);
    }

    private static List<List<Trace>> traces(List<StitchBlock> blocks, List<List<BlockRef>> origins) {
        return IntStream.range(0, blocks.size())
                .mapToObj(i -> Collections.nCopies(blocks.get(i).stitchCount(),
                        new Trace(origins.get(i).getFirst(), false)))
                .toList();
    }

    private static void add(ImportedDesign design, List<StitchBlock> blocks, List<List<BlockRef>> origins) {
        Transform transform = onSteps(design.transform());
        Point center = transform.isIdentity() ? Point.ORIGIN : center(design.source());
        boolean arrive = !blocks.isEmpty() || !transform.isIdentity();
        for (int i = 0; i < design.source().blocks().size(); i++) {
            StitchBlock source = design.source().blocks().get(i);
            ThreadColor thread = design.threads().getOrDefault(i, source.thread());
            List<Command> commands = transform.isIdentity()
                    ? source.commands()
                    : source.commands().stream().map(command -> moved(command, transform, center)).toList();
            if (arrive && Travel.moves(commands)) {
                commands = Travel.arriving(commands);
                arrive = false;
            }
            blocks.add(new StitchBlock(thread, design.id(), commands));
            origins.add(List.of(new BlockRef(design.id(), i)));
        }
    }

    private static Point center(StitchPlan source) {
        return source.bounds().map(Generate::middle).orElse(Point.ORIGIN);
    }

    private static Point middle(Bounds bounds) {
        return new Point(onStep((bounds.minX() + bounds.maxX()) / 2), onStep((bounds.minY() + bounds.maxY()) / 2));
    }

    private static double onStep(double mm) {
        return Math.rint(mm * STEPS_PER_MM) / STEPS_PER_MM;
    }

    /** The transform with its move rounded to whole steps. The document keeps the move as it was made. */
    private static Transform onSteps(Transform transform) {
        return new Transform(wholeSteps(transform.xMicrons()), wholeSteps(transform.yMicrons()),
                transform.milliDegrees(), transform.mirrored(), transform.scale());
    }

    private static long wholeSteps(long microns) {
        return (long) (Math.rint(microns / MICRONS_PER_STEP) * MICRONS_PER_STEP);
    }

    private static Command moved(Command command, Transform transform, Point center) {
        return switch (command) {
            case Command.Stitch(Point to) -> new Command.Stitch(transform.apply(to, center));
            case Command.Jump(Point to) -> new Command.Jump(transform.apply(to, center));
            case Command.Trim trim -> trim;
        };
    }
}
