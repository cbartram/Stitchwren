// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.StitchPlan;
import java.util.List;

/**
 * The state of the hoop canvas: what it shows, where the view is and whether the picture is there. Sizes and places
 * are in logical pixels, measured from the middle of the canvas. All methods are for the user interface thread.
 *
 * <p>The view shows the whole hoop, also when the canvas changes its size, until someone moves or zooms it. Opening a
 * design shows the whole hoop again. Another plan for the same design keeps the view, also when designs are moved,
 * added or taken out, or leave the field. Only "Whole hoop" brings those into view.
 *
 * @param <I> a tile as the user interface shows it
 */
public final class HoopModel<I> {
    private final TileScheduler<I> tiles;
    /** Stands for the open design, to tell another design from another plan of the same one. */
    private Object design;
    private StitchPlan plan;
    private Object shownFor;
    private Bounds field;
    /** The field and the design together. */
    private Bounds everything;
    /** What the view shows while nobody moved it, as it was when the design was opened or the whole hoop asked for. */
    private Bounds opened;
    private HoopContent content;
    private StitchPlan drawn;
    private HoopView view = new HoopView(0, 0, HoopView.MIN_SCALE);
    private boolean wholeHoop = true;
    private double width;
    private double height;

    public HoopModel(TileScheduler<I> tiles) {
        this.tiles = tiles;
    }

    /**
     * @param design   any object that stays the same for as long as the same design is open, or null
     * @param plan     the plan to draw, or null before the first design is open
     * @param selected the block to highlight, or a number without a block
     * @param field    the sewing field of the machine
     * @param fabric   the fabric color as 0xRRGGBB
     */
    public void show(Object design, StitchPlan plan, int selected, Bounds field, int fabric) {
        show(design, plan, selected, field, fabric, false);
    }

    /** @param flat whether threads are thin flat lines */
    public void show(Object design, StitchPlan plan, int selected, Bounds field, int fabric, boolean flat) {
        if (design != this.design) {
            this.design = design;
            tiles.clear();
            drawn = null;
            wholeHoop = true;
        }
        boolean fresh = design != shownFor || this.plan == null || !field.equals(this.field);
        shownFor = design;
        if (everything == null || plan != this.plan || !field.equals(this.field)) {
            this.plan = plan;
            this.field = field;
            everything = plan == null ? field : plan.bounds().map(bounds -> union(field, bounds)).orElse(field);
        }
        if (fresh) {
            opened = everything;
        }
        content = new HoopContent(plan == null ? new StitchPlan(List.of()) : plan, selected, field, fabric, flat);
        fitAgain();
    }

    public void resize(double width, double height) {
        this.width = width;
        this.height = height;
        fitAgain();
    }

    public HoopView view() {
        return view;
    }

    /** Sets the view as it is. */
    public void view(HoopView next) {
        view = next;
        wholeHoop = false;
    }

    /** The view that shows the whole hoop and all that is in the layout. */
    public HoopView wholeView() {
        return HoopView.fit(width, height, everything == null ? new Bounds(-1, -1, 1, 1) : everything);
    }

    public void showWholeHoop() {
        wholeHoop = true;
        opened = everything;
        fitAgain();
    }

    /** Zooms around a place, which stays where it is. A factor that isn't a positive number changes nothing. */
    public void zoom(double factor, double x, double y) {
        move(view.zoom(factor, x, y, Math.min(HoopView.MIN_SCALE, wholeView().scale())));
    }

    /** Shows a millimeter of the design as a millimeter on a screen of this many logical pixels per inch. */
    public void showRealSize(double dpi) {
        zoom(HoopView.realSizeScale(dpi) / view.scale(), 0, 0);
    }

    public void pan(double dx, double dy) {
        if (everything != null) {
            move(view.pan(dx, dy, everything));
        }
    }

    /**
     * What to paint now, on a canvas with this many device pixels to a logical one. Nothing before the canvas has a
     * size and something to show.
     *
     * @param zooming whether the scale is still changing
     */
    public TileScheduler.Picture<I> picture(double pixelRatio, boolean zooming) {
        int pixelWidth = (int) Math.ceil(width * pixelRatio);
        int pixelHeight = (int) Math.ceil(height * pixelRatio);
        if (content == null || pixelWidth < 1 || pixelHeight < 1) {
            return null;
        }
        TileScheduler.Picture<I> picture = tiles.update(content, view.centerX(), view.centerY(),
                view.scale() * pixelRatio, pixelWidth, pixelHeight, zooming);
        if (picture.outdated() || picture.failed()) {
            drawn = null;
        } else if (picture.complete()) {
            drawn = plan;
        }
        return picture;
    }

    /** The plan in the picture on screen, or null when it shows no design. */
    public StitchPlan drawnPlan() {
        return drawn;
    }

    private void move(HoopView next) {
        if (!next.equals(view)) {
            view = next;
            wholeHoop = false;
        }
    }

    private void fitAgain() {
        if (wholeHoop && width > 0 && height > 0 && everything != null) {
            view = HoopView.fit(width, height, opened);
        }
    }

    private static Bounds union(Bounds a, Bounds b) {
        return new Bounds(Math.min(a.minX(), b.minX()), Math.min(a.minY(), b.minY()),
                Math.max(a.maxX(), b.maxX()), Math.max(a.maxY(), b.maxY()));
    }
}
