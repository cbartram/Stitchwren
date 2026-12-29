// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.render.PreparedPlan;
import io.github.cbartram.stitchwren.render.RenderOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * What the picture shows, apart from where the view is. Two contents are the same only when they are one object.
 *
 * <p>A selected block is drawn last, in its own color and on top of everything, and all other blocks fade into the
 * fabric. So a block can be seen even where later ones cover it. Behind a pale thread the fabric gets darker.
 */
public final class HoopContent {
    /** How much of the fabric color the other blocks take on. */
    private static final double FADE = 0.75;
    /** A thread whose brightness is closer than this to the fabric is hard to see on it. */
    private static final double PALE = 40;
    private static final int DARKER_FABRIC = 0x8E8B84;

    private final StitchPlan plan;
    private final int selected;
    private final Bounds field;
    private final int fabric;
    private final boolean flat;
    private PreparedPlan prepared;

    /**
     * @param selected the block to highlight, counted from 0. A number without a block highlights nothing
     * @param fabric   the fabric color as 0xRRGGBB
     */
    public HoopContent(StitchPlan plan, int selected, Bounds field, int fabric) {
        this(plan, selected, field, fabric, false);
    }

    /** @param flat whether threads are thin flat lines */
    public HoopContent(StitchPlan plan, int selected, Bounds field, int fabric, boolean flat) {
        this.flat = flat;
        this.plan = plan;
        this.selected = selected >= 0 && selected < plan.blocks().size() ? selected : -1;
        this.field = field;
        this.fabric = this.selected < 0 ? fabric : behind(plan.blocks().get(this.selected).thread(), fabric);
    }

    /** The darker fabric for a thread that is hard to see on the usual one, if it can be seen better on it. */
    private static int behind(ThreadColor thread, int fabric) {
        double contrast = Math.abs(brightness(thread.rgb()) - brightness(fabric));
        boolean helps = Math.abs(brightness(thread.rgb()) - brightness(DARKER_FABRIC)) > contrast;
        return contrast < PALE && helps ? DARKER_FABRIC : fabric;
    }

    public StitchPlan plan() {
        return plan;
    }

    /** The fabric color of the picture. */
    public int fabric() {
        return fabric;
    }

    RenderOptions options() {
        return new RenderOptions(fabric, Optional.of(field), false, flat);
    }

    /** Made on first use, by one of the threads that draw. */
    synchronized PreparedPlan prepared() {
        if (prepared == null) {
            prepared = PreparedPlan.of(shown());
        }
        return prepared;
    }

    /** The plan as it is drawn. */
    StitchPlan shown() {
        if (selected < 0) {
            return plan;
        }
        List<StitchBlock> blocks = new ArrayList<>();
        for (int i = 0; i < plan.blocks().size(); i++) {
            if (i != selected) {
                StitchBlock block = plan.blocks().get(i);
                blocks.add(block.withThread(faded(block.thread())));
            }
        }
        blocks.add(plan.blocks().get(selected));
        return new StitchPlan(blocks);
    }

    /** The color of a thread that isn't highlighted. */
    ThreadColor faded(ThreadColor thread) {
        int rgb = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            double channel = (thread.rgb() >> shift & 0xFF) * (1 - FADE) + (fabric >> shift & 0xFF) * FADE;
            rgb |= (int) Math.round(channel) << shift;
        }
        return new ThreadColor(rgb, thread.name(), thread.brand(), thread.code());
    }

    private static double brightness(int rgb) {
        return 0.299 * (rgb >> 16 & 0xFF) + 0.587 * (rgb >> 8 & 0xFF) + 0.114 * (rgb & 0xFF);
    }
}
