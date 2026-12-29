// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.arrange.Field;
import io.github.cbartram.stitchwren.engine.arrange.FitToHoop;
import io.github.cbartram.stitchwren.engine.arrange.Outline;
import io.github.cbartram.stitchwren.engine.arrange.Placed;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.rules.HoopFit;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Fix;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.IntStream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Says what the check found in the words of what is in the hoop. The check only sees the stitches. Here it is known
 * which designs they come from, so that those outside of the field are named, and what can be done in the window is
 * said. From two designs on, the whole is called the layout.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class LayoutFindings {
    private static final String OUTSIDE = "OUTSIDE_FIELD";

    /** One design in the hoop, with its stitches as read. */
    record Design(String name, StitchPlan source, Transform transform) {
    }

    /** A design that reaches outside of the field, and how far. */
    private record Out(String name, double byMm, boolean larger) {
    }

    /** The name of a fix for a layout of this many designs. */
    static String fixName(Correction correction, int designs) {
        if (designs > 1 && correction instanceof Correction.FitInField fit) {
            return fit.shrinks() ? "Shrink everything to fit" : "Center everything";
        }
        return Fix.label(correction);
    }

    static List<Finding> say(List<Finding> found, StitchPlan plan, List<Design> designs, MachineProfile machine,
                             LengthUnit unit) {
        return found.stream().map(finding -> {
            if (finding.code().equals(OUTSIDE)) {
                return designs.size() > 1 ? outside(finding, plan, designs, machine, unit)
                        : tooLarge(finding, plan, designs, machine, unit);
            }
            return designs.size() > 1 ? ofTheLayout(finding) : finding;
        }).toList();
    }

    private static Finding ofTheLayout(Finding finding) {
        String message = finding.message()
                .replace("Use a design with fewer stitches, or split this one in two with the program that made it "
                        + "and sew one after the other.", "Take a design out, and sew it on its own afterwards.")
                .replace("The design has", "The layout has")
                .replace("the design has no trim", "the layout has no trim")
                .replace("can't hold this design", "can't hold this layout");
        return new Finding(finding.severity(), finding.code(), message, finding.fix());
    }

    /** One design that no fix brings into the field. The arranging may still do it. */
    private static Finding tooLarge(Finding finding, StitchPlan plan, List<Design> designs, MachineProfile machine,
                                    LengthUnit unit) {
        Optional<Placed> placed = designs.stream().findFirst().flatMap(LayoutFindings::placed);
        if (finding.fix().isPresent() || placed.isEmpty()) {
            return finding;
        }
        Field field = Field.of(machine);
        Bounds sewn = HoopFit.written(plan).orElseThrow();
        String size = unit.field(machine.fieldWidthMm(), machine.fieldHeightMm());
        // Where the stitches fit, it is the way between them that reaches outside.
        String problem = sewn.width() <= machine.fieldWidthMm() && sewn.height() <= machine.fieldHeightMm()
                ? text("The design is %s, but the hoop also moves where nothing is sewn, and that reaches outside of "
                        + "the %s field of the %s.", unit.size(sewn.width(), sewn.height()), size, machine.name())
                : text("The design is %s, too big for the %s field of the %s.",
                        unit.size(sewn.width(), sewn.height()), size, machine.name());
        String help;
        FitToHoop.Result fitted = FitToHoop.fit(List.of(placed.get()), field);
        if (fitted.fits()) {
            help = text(" Click it in the tab Designs and choose Fit to the hoop there or in the Edit menu. That "
                    + "shrinks it by about %d %%. It keeps every stitch, so they then lie closer together.",
                    percentSmaller(fitted.factor()));
        } else if (turnThatFits(placed.get(), field).isPresent()) {
            help = text(" Click it in the tab Designs, type %d into Angle and then choose Fit to the hoop, which "
                    + "shrinks it and keeps every stitch.", turnThatFits(placed.get(), field).getAsInt());
        } else {
            help = " Nothing here makes it small enough, so it can't be sewn on this machine. Make it smaller with "
                    + "the program that made it.";
        }
        return new Finding(finding.severity(), finding.code(), problem + help);
    }

    /**
     * An angle at which "Fit to the hoop" can do what it can't as the design lies now. A long design is best laid
     * across a corner, so that is tried first.
     */
    private static OptionalInt turnThatFits(Placed placed, Field field) {
        return IntStream.concat(IntStream.of(45, 135), IntStream.iterate(5, angle -> angle < 180, angle -> angle + 5))
                .filter(angle -> FitToHoop.fit(List.of(placed.with(placed.transform().turnedTo(angle))), field).fits())
                .findFirst();
    }

    private static Finding outside(Finding finding, StitchPlan plan, List<Design> designs, MachineProfile machine,
                                   LengthUnit unit) {
        Field field = Field.of(machine);
        List<Out> out = new ArrayList<>();
        // Larger than the field, with and without a way to shrink them here.
        List<String> shrinkable = new ArrayList<>();
        List<String> turnable = new ArrayList<>();
        List<String> tooLarge = new ArrayList<>();
        for (Design design : designs) {
            placed(design).filter(placed -> !placed.inside(field)).ifPresent(placed -> {
                Out one = out(design.name(), placed, field);
                out.add(one);
                if (one.larger()) {
                    if (FitToHoop.fit(List.of(placed), field).fits()) {
                        shrinkable.add(design.name());
                        return;
                    }
                    turnThatFits(placed, field).ifPresentOrElse(
                            angle -> turnable.add(design.name() + " (Angle " + angle + ")"),
                            () -> tooLarge.add(design.name()));
                }
            });
        }
        if (out.isEmpty()) {
            return ofTheLayout(finding);
        }
        String size = unit.field(machine.fieldWidthMm(), machine.fieldHeightMm());
        StringBuilder message = new StringBuilder();
        if (out.size() == 1) {
            message.append(text("%s lies %s outside of the %s sewing field of the %s.", out.getFirst().name(),
                    unit.format(out.getFirst().byMm()), size, machine.name()));
        } else {
            List<String> each = out.stream().map(one -> one.name() + " by " + unit.format(one.byMm())).toList();
            message.append(text("These designs lie outside of the %s sewing field of the %s: %s and %s.", size,
                    machine.name(), String.join(", ", each.subList(0, each.size() - 1)), each.getLast()));
        }
        if (shrinkable.isEmpty() && turnable.isEmpty() && tooLarge.isEmpty()) {
            message.append(out.size() == 1 ? " Move it back." : " Move them back.");
        }
        if (!shrinkable.isEmpty()) {
            message.append(text(" Larger than the field, so that moving isn't enough: %s. Pick such a design in the "
                    + "tab Designs and choose Fit to the hoop, which shrinks it and keeps every stitch.",
                    String.join(", ", shrinkable)));
        }
        if (!turnable.isEmpty()) {
            message.append(text(" Too large for Fit to the hoop as it lies: %s. Pick such a design in the tab Designs, "
                    + "type that into Angle and then choose Fit to the hoop.", String.join(", ", turnable)));
        }
        if (!tooLarge.isEmpty()) {
            message.append(text(" Too large even for Fit to the hoop: %s. Take such a design out with its X in the "
                    + "tab Designs, or make it smaller with the program that made it.",
                    String.join(", ", tooLarge)));
        }
        Optional<Fix> fix = finding.fix().map(found -> new Fix(fixName(found.change(), designs.size()),
                found.change()));
        if (fix.isPresent() && fix.get().change() instanceof Correction.FitInField fit) {
            message.append(fit.shrinks()
                    ? text(" Or click %s, which makes every design about %d %% smaller, also those inside.",
                            fix.get().label(),
                            percentSmaller(HoopFit.fit(plan, machine).map(HoopFit.Fitted::scale).orElse(1.0)))
                    : text(" Or click %s, which moves all designs together, so that they keep their places to each "
                            + "other.", fix.get().label()));
        }
        return new Finding(finding.severity(), finding.code(), message.toString(), fix);
    }

    private static Out out(String name, Placed placed, Field field) {
        Bounds reach = placed.outline().reach(placed.transform());
        Bounds limit = field.bounds();
        double by = Math.max(Math.max(limit.minX() - reach.minX(), reach.maxX() - limit.maxX()),
                Math.max(limit.minY() - reach.minY(), reach.maxY() - limit.maxY()));
        return new Out(name, by, reach.width() > limit.width() || reach.height() > limit.height());
    }

    private static Optional<Placed> placed(Design design) {
        return Outline.of(design.source()).map(outline -> new Placed(outline, design.transform()));
    }

    private static long percentSmaller(double factor) {
        return Math.max(1, (long) Math.ceil((1 - factor) * 100));
    }

    private static String text(String format, Object... values) {
        return String.format(Locale.ROOT, format, values);
    }
}
