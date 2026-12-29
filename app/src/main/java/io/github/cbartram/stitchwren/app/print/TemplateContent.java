// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.print;

import io.github.cbartram.stitchwren.engine.rules.HoopFit;
import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel;
import io.github.cbartram.stitchwren.app.model.LengthUnit;
import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.ArrayList;
import java.util.List;

/**
 * What a template says about a design.
 *
 * @param design  the area that is sewn, around the middle of the sewing field
 * @param field   the sewing field
 * @param threads one for each part, in sewing order
 */
public record TemplateContent(String name, int stitches, int threadChanges, Bounds design, Bounds field,
                              LengthUnit unit, List<Thread> threads) {
    private static final String LEFT_TO_RIGHT = "\u200E";

    public TemplateContent {
        threads = List.copyOf(threads);
    }

    /** The template of a plan, or an error when it has no stitches. */
    public static TemplateContent of(String name, StitchPlan plan, Bounds field, LengthUnit unit) {
        List<Thread> threads = new ArrayList<>();
        for (StitchBlock block : plan.blocks()) {
            ThreadColor thread = block.thread();
            String number = isolated((thread.brand() + " " + thread.code()).strip());
            String text = isolated(DesignFactsViewModel.threadName(thread))
                    + (thread.code().isBlank() ? "" : ", " + number);
            threads.add(new Thread((threads.size() + 1) + ". " + text, thread.rgb()));
        }
        return new TemplateContent(isolated(name), plan.stitchCount(), plan.threadChanges(),
                HoopFit.written(plan).orElseThrow(), field, unit, threads);
    }

    /**
     * A name that stays between what is written before and after it. Format characters, such as the one that turns
     * the writing around, are left out, line breaks become spaces, and characters beyond the basic plane of Unicode,
     * such as emoji, become question marks, because the fonts of a printout don't have them. A name with letters that
     * are written from right to left gets a mark for left to right on both sides, so that the line keeps its order.
     */
    private static String isolated(String name) {
        StringBuilder clean = new StringBuilder();
        boolean rightToLeft = false;
        for (int c : name.codePoints().toArray()) {
            if (Character.isISOControl(c) || Character.isWhitespace(c)) {
                clean.append(' ');
            } else if (Character.getType(c) != Character.FORMAT) {
                clean.append(c > 0xFFFF ? "?" : Character.toString(c));
                byte direction = Character.getDirectionality(c);
                rightToLeft |= direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT
                        || direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC;
            }
        }
        return rightToLeft ? LEFT_TO_RIGHT + clean + LEFT_TO_RIGHT : clean.toString();
    }

    /**
     * @param text the number of the part, the name of the thread and its number
     * @param rgb  the color as 0xRRGGBB
     */
    public record Thread(String text, int rgb) {
    }
}
