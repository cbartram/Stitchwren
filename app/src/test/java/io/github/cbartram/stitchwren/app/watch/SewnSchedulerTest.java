// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.watch;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.hoop.MeasureDesign;
import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.render.PixelArea;
import io.github.cbartram.stitchwren.render.PlanRenderer;
import io.github.cbartram.stitchwren.render.PreparedPlan;
import io.github.cbartram.stitchwren.render.RenderOptions;
import java.awt.image.BufferedImage;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class SewnSchedulerTest {
    private static final Bounds FIELD = new Bounds(-50, -50, 50, 50);
    private final StitchPlan plan = MeasureDesign.create(20_000);
    private final SewnScheduler.Look look = new SewnScheduler.Look(plan, 8, FIELD, 0xF6F3EC, false);

    private SewnScheduler.Request request(int stitches) {
        return new SewnScheduler.Request(look, 0, 0, 900, 900, stitches);
    }

    @Test
    void atTheLastStitchItIsTheNormalPictureInEveryPixel() {
        BufferedImage normal = PlanRenderer.render(PreparedPlan.of(plan), new PixelArea(-512, -512, 1024, 1024, 8),
                new RenderOptions(look.fabric(), Optional.of(FIELD), false));
        try (SewnScheduler sewn = new SewnScheduler(Runnable::run, _ -> { })) {
            // Some frames on the way, so that there are kept pictures.
            sewn.draw(request(19_999));
            sewn.draw(request(300));
            SewnScheduler.Frame frame = sewn.draw(request(20_000));

            int size = look.blockSize();
            for (SewnScheduler.Block block : frame.blocks()) {
                int[] expected = normal.getRGB(512 + block.x() * size, 512 + block.y() * size, size, size, null, 0,
                        size);
                assertThat(block.pixels()).containsExactly(expected);
            }
        }
    }

    @Test
    void aBlockThatLooksTheSameKeepsItsPixels() {
        try (SewnScheduler sewn = new SewnScheduler(Runnable::run, _ -> { })) {
            SewnScheduler.Frame before = sewn.draw(request(10_050));
            SewnScheduler.Frame after = sewn.draw(request(10_051));

            long changed = 0;
            for (int i = 0; i < before.blocks().size(); i++) {
                changed += before.blocks().get(i).pixels() == after.blocks().get(i).pixels() ? 0 : 1;
            }
            assertThat(changed).isBetween(1L, 4L);
        }
    }

    @Test
    void whatIsKeptStaysBelowTheLimit() {
        try (SewnScheduler sewn = new SewnScheduler(Runnable::run, _ -> { })) {
            for (int i = 0; i < 20; i++) {
                sewn.draw(new SewnScheduler.Request(look, i * 30 - 300, 0, 900, 900, 19_999));
            }

            assertThat(sewn.keptBytes()).isBetween(0L, SewnScheduler.MOST_KEPT);
        }
    }

    @Test
    void closingDoesNotWaitForThePictureThatIsBeingDrawn() throws InterruptedException {
        CountDownLatch drawing = new CountDownLatch(1);
        CountDownLatch over = new CountDownLatch(1);
        SewnScheduler sewn = new SewnScheduler(Runnable::run, _ -> { }, () -> { }, () -> {
            drawing.countDown();
            try {
                over.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
        sewn.request(request(500));
        assertThat(drawing.await(30, TimeUnit.SECONDS)).isTrue();

        long before = System.nanoTime();
        sewn.close();

        assertThat(Duration.ofNanos(System.nanoTime() - before)).isLessThan(Duration.ofMillis(100));
        over.countDown();
    }

    @Test
    void anErrorWhileDrawingIsToldAndNoHalfPictureComes() throws InterruptedException {
        LinkedBlockingQueue<String> heard = new LinkedBlockingQueue<>();
        try (SewnScheduler sewn = new SewnScheduler(Runnable::run, _ -> heard.add("frame"), () -> heard.add("failed"),
                () -> {
                    throw new OutOfMemoryError("for this test");
                })) {
            sewn.request(request(500));

            assertThat(heard.poll(30, TimeUnit.SECONDS)).isEqualTo("failed");
        }
    }

    @Test
    void framesComeFromItsOwnThreadAndNoneAfterItIsClosed() throws InterruptedException {
        LinkedBlockingQueue<SewnScheduler.Frame> frames = new LinkedBlockingQueue<>();
        SewnScheduler sewn = new SewnScheduler(Runnable::run, frames::add);
        sewn.request(request(500));

        assertThat(frames.poll(30, TimeUnit.SECONDS)).isNotNull().extracting(SewnScheduler.Frame::stitches)
                .isEqualTo(500);
        sewn.close();
        sewn.request(request(600));
        assertThat(frames.poll(200, TimeUnit.MILLISECONDS)).isNull();
    }
}
