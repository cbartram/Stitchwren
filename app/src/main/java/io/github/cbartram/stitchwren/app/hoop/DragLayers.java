// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.document.BlockRef;
import io.github.cbartram.stitchwren.engine.document.DesignObject;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.Stitched;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.render.PixelArea;
import io.github.cbartram.stitchwren.render.PlanRenderer;
import io.github.cbartram.stitchwren.render.PreparedPlan;
import io.github.cbartram.stitchwren.render.RenderOptions;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The pictures that the hoop shows while designs are dragged: the designs that move, apart from those that stay, on top
 * of each other in sewing order. The lowest picture has the fabric and the sewing field. All others are clear where
 * they have no thread. A highlighted part looks as it does in the tiles: it lies on top, and the others are faded.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class DragLayers {
    /** More runs of designs that move and stay than this are drawn as three: below, moving and above. */
    private static final int MOST_RUNS = 5;
    /** A moving picture that would have more pixels than this is drawn with less detail. */
    private static final double MOST_PIXELS = 8_000_000;
    private static final int BAND = 128;
    /** Room around the middle of the outer threads. */
    private static final double EDGE_MM = 0.5;

    /**
     * What is on screen when a drag begins.
     *
     * @param document whose designs are drawn
     * @param moving   the designs that are dragged
     * @param centerX  the position at the middle of the canvas, in millimeters
     * @param scale    device pixels per millimeter
     * @param width    of the canvas, in device pixels
     * @param fabric   the fabric color as 0xRRGGBB
     * @param field    the sewing field
     * @param selected the highlighted block of the plan, or a number without a block
     */
    public record Request(Document document, Set<ObjectId> moving, double centerX, double centerY, double scale,
                          int width, int height, int fabric, Bounds field, int selected, boolean flat) {

        /** With threads that have light and shadow. */
        public Request(Document document, Set<ObjectId> moving, double centerX, double centerY, double scale,
                          int width, int height, int fabric, Bounds field, int selected) {
            this(document, moving, centerX, centerY, scale, width, height, fabric, field, selected, false);
        }
    }

    /**
     * One picture. Its pixels have the color already multiplied by the alpha value.
     *
     * @param left  where it lies, in device pixels from the left of the canvas
     * @param moves whether it goes with the drag
     */
    public record Layer(BufferedImage image, double left, double top, double width, double height, boolean moves) {
    }

    private record Run(boolean moving, List<DesignObject> designs) {
    }

    /** The highlighted part: how the others look, what it is made of, and its blocks as they are found. */
    private record Highlight(HoopContent look, Set<BlockRef> parts, List<StitchBlock> staying,
                             List<StitchBlock> moving) {
    }

    /** The pictures, the lowest first. */
    public static List<Layer> draw(Request request) {
        List<Run> runs = runs(request.document().objects(), request.moving());
        Highlight highlight = highlight(request);
        List<Layer> layers = new ArrayList<>();
        boolean base = !runs.isEmpty() && !runs.getFirst().moving();
        layers.add(base(request, plan(request, base ? runs.getFirst().designs() : List.of(), false, highlight),
                highlight == null ? request.fabric() : highlight.look().fabric()));
        for (Run run : runs.subList(base ? 1 : 0, runs.size())) {
            add(layers, request, plan(request, run.designs(), run.moving(), highlight), run.moving());
        }
        if (highlight != null) {
            add(layers, request, new StitchPlan(highlight.staying()), false);
            add(layers, request, new StitchPlan(highlight.moving()), true);
        }
        return layers;
    }

    private static void add(List<Layer> layers, Request request, StitchPlan plan, boolean moves) {
        plan.bounds()
                .flatMap(bounds -> moves ? around(request, bounds) : Optional.of(canvas(request)))
                .ifPresent(area -> layers.add(clear(request, plan, area, moves)));
    }

    private static Highlight highlight(Request request) {
        if (request.selected() < 0) {
            return null;
        }
        Stitched whole = stitch(request.document(), request.document().objects());
        if (request.selected() >= whole.plan().blocks().size()) {
            return null;
        }
        return new Highlight(new HoopContent(whole.plan(), request.selected(), request.field(), request.fabric(),
                request.flat()),
                Set.copyOf(whole.origins().get(request.selected())), new ArrayList<>(), new ArrayList<>());
    }

    /**
     * The stitches of some designs as they are drawn. While a part is highlighted, its blocks are kept back to go on
     * top, and the others are faded.
     */
    private static StitchPlan plan(Request request, List<DesignObject> designs, boolean moves, Highlight highlight) {
        Stitched stitched = stitch(request.document(), designs);
        if (highlight == null) {
            return stitched.plan();
        }
        List<StitchBlock> others = new ArrayList<>();
        for (int i = 0; i < stitched.plan().blocks().size(); i++) {
            StitchBlock block = stitched.plan().blocks().get(i);
            if (Collections.disjoint(stitched.origins().get(i), highlight.parts())) {
                others.add(block.withThread(highlight.look().faded(block.thread())));
            } else {
                (moves ? highlight.moving() : highlight.staying()).add(block);
            }
        }
        return new StitchPlan(others);
    }

    private static List<Run> runs(List<DesignObject> designs, Set<ObjectId> moving) {
        List<Run> runs = new ArrayList<>();
        for (DesignObject design : designs) {
            boolean moves = moving.contains(design.id());
            if (runs.isEmpty() || runs.getLast().moving() != moves) {
                runs.add(new Run(moves, new ArrayList<>()));
            }
            runs.getLast().designs().add(design);
        }
        if (runs.size() <= MOST_RUNS) {
            return runs;
        }
        int first = runs.getFirst().moving() ? 0 : 1;
        List<DesignObject> below = first == 0 ? List.of() : runs.getFirst().designs();
        List<DesignObject> rest = runs.subList(first, runs.size()).stream()
                .flatMap(run -> run.designs().stream())
                .toList();
        List<Run> three = new ArrayList<>();
        if (!below.isEmpty()) {
            three.add(new Run(false, below));
        }
        three.add(new Run(true, rest.stream().filter(design -> moving.contains(design.id())).toList()));
        three.add(new Run(false, rest.stream().filter(design -> !moving.contains(design.id())).toList()));
        return three;
    }

    /** The stitches of some designs of the document, without the fix that would move them into the middle. */
    private static Stitched stitch(Document document, List<DesignObject> designs) {
        if (designs.isEmpty()) {
            return Stitched.EMPTY;
        }
        List<Correction> fixes = document.fixes().stream()
                .filter(fix -> !(fix instanceof Correction.FitInField))
                .toList();
        Document some = new Document(designs, fixes, document.fewerThreadChanges(), document.lastId());
        return document.objects().size() > 1 ? PlanChain.runPartOfLayout(some) : PlanChain.run(some);
    }

    private static Layer base(Request request, StitchPlan stitches, int fabric) {
        PixelArea area = canvas(request);
        BufferedImage picture = render(PreparedPlan.of(stitches), area,
                new RenderOptions(fabric, Optional.of(request.field()), false, request.flat()));
        return new Layer(picture, 0, 0, request.width(), request.height(), false);
    }

    private static double originX(Request request, double scale) {
        return Math.rint(request.width() / 2.0 - request.centerX() * request.scale()) * (scale / request.scale());
    }

    private static double originY(Request request, double scale) {
        return Math.rint(request.height() / 2.0 - request.centerY() * request.scale()) * (scale / request.scale());
    }

    /** The pixels of the canvas, on the same grid as the tiles. */
    private static PixelArea canvas(Request request) {
        return new PixelArea((int) -originX(request, request.scale()), (int) -originY(request, request.scale()),
                request.width(), request.height(), request.scale());
    }

    /** The pixels of a moving design, also a canvas beside the one on screen, because it can be dragged into view. */
    private static Optional<PixelArea> around(Request request, Bounds bounds) {
        double scale = request.scale();
        double originX = originX(request, scale);
        double originY = originY(request, scale);
        double left = Math.max((bounds.minX() - EDGE_MM) * scale, -request.width() - originX);
        double top = Math.max((bounds.minY() - EDGE_MM) * scale, -request.height() - originY);
        double right = Math.min((bounds.maxX() + EDGE_MM) * scale, 2.0 * request.width() - originX);
        double bottom = Math.min((bounds.maxY() + EDGE_MM) * scale, 2.0 * request.height() - originY);
        if (right <= left || bottom <= top) {
            return Optional.empty();
        }
        double less = Math.min(1, Math.sqrt(MOST_PIXELS / ((right - left) * (bottom - top))));
        int x = (int) Math.floor(left * less);
        int y = (int) Math.floor(top * less);
        return Optional.of(new PixelArea(x, y, Math.max(1, (int) Math.ceil(right * less) - x),
                Math.max(1, (int) Math.ceil(bottom * less) - y), scale * less));
    }

    /**
     * A picture without fabric. The threads are drawn on black and on white: where both give the same, the thread
     * covers the fabric, and where they differ by all there is, nothing does.
     */
    private static Layer clear(Request request, StitchPlan stitches, PixelArea area, boolean moves) {
        PreparedPlan plan = PreparedPlan.of(stitches);
        BufferedImage onBlack = render(plan, area,
                new RenderOptions(0, Optional.empty(), false, request.flat()));
        BufferedImage onWhite = render(plan, area,
                new RenderOptions(0xFFFFFF, Optional.empty(), false, request.flat()));
        int[] black = pixels(onBlack);
        int[] white = pixels(onWhite);
        for (int i = 0; i < black.length; i++) {
            int alpha = Math.clamp(255 - ((white[i] >> 8 & 0xFF) - (black[i] >> 8 & 0xFF)), 0, 255);
            black[i] = alpha << 24 | Math.min(black[i] >> 16 & 0xFF, alpha) << 16
                    | Math.min(black[i] >> 8 & 0xFF, alpha) << 8 | Math.min(black[i] & 0xFF, alpha);
        }
        double zoom = request.scale() / area.pixelsPerMm();
        return new Layer(onBlack, (originX(request, area.pixelsPerMm()) + area.left()) * zoom,
                (originY(request, area.pixelsPerMm()) + area.top()) * zoom, area.width() * zoom,
                area.height() * zoom, moves);
    }

    /** Draws in bands, several at the same time. */
    private static BufferedImage render(PreparedPlan plan, PixelArea area, RenderOptions options) {
        BufferedImage picture = new BufferedImage(area.width(), area.height(), BufferedImage.TYPE_INT_RGB);
        int[] all = pixels(picture);
        IntStream.range(0, (area.height() + BAND - 1) / BAND).parallel().forEach(band -> {
            int top = band * BAND;
            BufferedImage part = PlanRenderer.render(plan, new PixelArea(area.left(), area.top() + top, area.width(),
                    Math.min(BAND, area.height() - top), area.pixelsPerMm()), options);
            int[] drawn = pixels(part);
            System.arraycopy(drawn, 0, all, top * area.width(), drawn.length);
        });
        return picture;
    }

    private static int[] pixels(BufferedImage picture) {
        return ((DataBufferInt) picture.getRaster().getDataBuffer()).getData();
    }
}
