// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.FileBytes;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.SourceFile;
import io.github.cbartram.stitchwren.render.PixelArea;
import io.github.cbartram.stitchwren.render.PlanRenderer;
import io.github.cbartram.stitchwren.render.PreparedPlan;
import io.github.cbartram.stitchwren.render.RenderOptions;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DragLayersTest {
    private static final int FABRIC = 0xF6F3EC;
    private static final Bounds FIELD = new Bounds(-30, -30, 30, 30);

    private static StitchPlan bar(int rgb, double x, double y) {
        List<Command> commands = new ArrayList<>();
        commands.add(new Command.Jump(new Point(x - 8, y)));
        for (int i = 0; i < 40; i++) {
            commands.add(new Command.Stitch(new Point(i % 2 == 0 ? x + 8 : x - 8, y + i * 0.15)));
        }
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(rgb, "", "", ""), commands)));
    }

    private static SourceFile file() {
        return new SourceFile("bars.pes", "PES", FileBytes.of(new byte[] {1}), List.of());
    }

    private static Document document() {
        SourceFile file = file();
        return Document.EMPTY.add(file, bar(0xCC2020, -3, -3))
                .add(file, bar(0x20CC20, 0, 0))
                .add(file, bar(0x2020CC, 3, 3));
    }

    private static int blend(int below, int above) {
        int alpha = above >>> 24;
        int result = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int channel = (above >> shift & 0xFF) + ((below >> shift & 0xFF) * (255 - alpha) + 127) / 255;
            result |= Math.min(255, channel) << shift;
        }
        return result;
    }

    @Test
    void theLayersOnTopOfEachOtherLookLikeTheLayoutInItsSewingOrder() {
        Document document = document();
        ObjectId middle = document.objects().get(1).id();
        DragLayers.Request request = new DragLayers.Request(document, Set.of(middle), 0, 0, 8, 400, 300, FABRIC, FIELD, -1);

        List<DragLayers.Layer> layers = DragLayers.draw(request);

        assertThat(layers).extracting(DragLayers.Layer::moves).containsExactly(false, true, false);
        // Where soft edges of two threads share a pixel, stacking pictures differs a little from drawing them at once.
        assertThat(pixelsApart(layers, PlanChain.run(document).plan(), FABRIC)).isLessThan(60);
    }

    @Test
    void aHighlightedPartLooksDuringADragAsItDoesInTheTiles() {
        Document document = document();
        StitchPlan plan = PlanChain.run(document).plan();
        // The part that is sewn first moves and lies on top. The one in the middle stays and lies on top.
        for (int selected : new int[] {0, 1}) {
            DragLayers.Request request = new DragLayers.Request(document, Set.of(document.objects().get(0).id()), 0,
                    0, 8, 400, 300, FABRIC, FIELD, selected);
            HoopContent tiles = new HoopContent(plan, selected, FIELD, FABRIC);

            List<DragLayers.Layer> layers = DragLayers.draw(request);

            assertThat(layers.getLast().moves()).isEqualTo(selected == 0);
            assertThat(pixelsApart(layers, tiles.shown(), tiles.fabric())).isLessThan(60);
        }
    }

    private static int pixelsApart(List<DragLayers.Layer> layers, StitchPlan plan, int fabric) {
        BufferedImage whole = PlanRenderer.render(PreparedPlan.of(plan), new PixelArea(-200, -150, 400, 300, 8),
                new RenderOptions(fabric, Optional.of(FIELD), false));
        int far = 0;
        for (int y = 0; y < 300; y++) {
            for (int x = 0; x < 400; x++) {
                int seen = 0;
                for (DragLayers.Layer layer : layers) {
                    int atX = x - (int) layer.left();
                    int atY = y - (int) layer.top();
                    if (atX >= 0 && atY >= 0 && atX < layer.image().getWidth() && atY < layer.image().getHeight()) {
                        int pixel = layer.image().getRGB(atX, atY);
                        int raw = layer.image().getRaster().getDataBuffer().getElem(atY * layer.image().getWidth()
                                + atX);
                        seen = layer == layers.getFirst() ? pixel : blend(seen, raw);
                    }
                }
                int expected = whole.getRGB(x, y);
                for (int shift = 16; shift >= 0; shift -= 8) {
                    if (Math.abs((seen >> shift & 0xFF) - (expected >> shift & 0xFF)) > 8) {
                        far++;
                        break;
                    }
                }
            }
        }
        return far;
    }

    @Test
    void aDesignThatMovesIsDrawnAlsoWhereItIsBesideTheCanvas() {
        Document document = Document.EMPTY.add(file(), bar(0, 40, 0));
        DragLayers.Request request = new DragLayers.Request(document, Set.of(document.objects().getFirst().id()), 0, 0,
                8, 400, 300, FABRIC, FIELD, -1);

        List<DragLayers.Layer> layers = DragLayers.draw(request);

        assertThat(layers).hasSize(2);
        assertThat(layers.get(1).left()).isGreaterThan(400);
    }
}
