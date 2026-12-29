// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import io.github.cbartram.stitchwren.app.model.LengthUnit;
import io.github.cbartram.stitchwren.engine.arrange.Field;
import io.github.cbartram.stitchwren.engine.arrange.Placed;
import io.github.cbartram.stitchwren.engine.arrange.Reference;
import io.github.cbartram.stitchwren.engine.arrange.Values;
import java.util.List;
import java.util.Locale;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** What a screen reader hears about the hoop. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Announcement {
    /**
     * @param names  of the picked designs
     * @param picked the same designs as they are placed
     */
    public static String of(List<String> names, List<Placed> picked, Field field, LengthUnit unit) {
        if (picked.isEmpty()) {
            return "Hoop. No design is picked.";
        }
        Values values = Values.of(picked, Reference.CENTER);
        String what = picked.size() == 1 ? names.getFirst() + " picked"
                : picked.size() + " designs picked: " + String.join(", ", names);
        String turned = values.degrees() == 0 ? "" : String.format(Locale.ROOT, ", turned by %.0f degrees",
                values.degrees());
        String outside = picked.stream().allMatch(design -> design.inside(field)) ? ""
                : " Outside of the sewing field.";
        return "Hoop. " + what + ", middle " + unit.format(Math.abs(values.xMm()))
                + (values.xMm() < 0 ? " left" : " right") + " and " + unit.format(Math.abs(values.yMm()))
                + (values.yMm() < 0 ? " up" : " down") + " of the hoop center, size "
                + unit.format(values.widthMm(), values.heightMm()) + turned + "." + outside;
    }

    /** What the hoop says in words while a design is dragged out of the field. Empty while all are inside. */
    public static String outside(List<String> names) {
        if (names.isEmpty()) {
            return "";
        }
        return (names.size() == 1 ? names.getFirst() + " is" : names.size() + " designs are")
                + " outside of the sewing field";
    }
}
