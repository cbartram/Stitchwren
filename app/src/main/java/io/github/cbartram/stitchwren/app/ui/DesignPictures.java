// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.library.Thumbnail;
import io.github.cbartram.stitchwren.app.library.Thumbnailer;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.document.DesignObject;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;

/**
 * The small pictures of the list of designs, with the threads and the turn of each design. They are drawn in the
 * background and kept. A picture doesn't hold the stitches that it is of, so they go when the layout and its history
 * let go of them, and the picture goes after them.
 */
final class DesignPictures {
    private static final int PIXELS = 80;
    private static final int KEPT = 200;

    private final Executor background;
    private final Runnable drawn;
    private final ReferenceQueue<StitchPlan> gone = new ReferenceQueue<>();
    private final Map<Key, Picture> pictures = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, Picture> eldest) {
            return size() > KEPT;
        }
    };

    /** @param drawn runs on the user interface thread when a picture is there */
    DesignPictures(Executor background, Runnable drawn) {
        this.background = background;
        this.drawn = drawn;
    }

    /** The picture of a design, or null while it is being drawn or when there is nothing to draw. */
    Image of(Document document, DesignObject object) {
        ImportedDesign design = switch (object) {
            case ImportedDesign imported -> imported;
        };
        for (Reference<? extends StitchPlan> old = gone.poll(); old != null; old = gone.poll()) {
            pictures.remove(old);
        }
        Transform transform = design.transform();
        Key key = new Key(design.source(), design.threads(), transform.milliDegrees(), transform.mirrored(), gone);
        Picture known = pictures.get(key);
        if (known != null) {
            return known.image;
        }
        Picture picture = new Picture();
        pictures.put(key, picture);
        ImportedDesign alone = design.withTransform(
                new Transform(0, 0, transform.milliDegrees(), transform.mirrored(), 1));
        Document one = new Document(List.of(alone), List.of(), false, document.lastId());
        background.execute(() -> {
            Optional<Thumbnail.Picture> pixels;
            try {
                pixels = Thumbnailer.small(PlanChain.run(one).plan(), PIXELS);
            } catch (RuntimeException e) {
                System.getLogger(DesignPictures.class.getName())
                        .log(System.Logger.Level.WARNING, "Drawing a picture of a design failed", e);
                return;
            }
            pixels.ifPresent(found -> Platform.runLater(() -> {
                WritableImage image = new WritableImage(found.width(), found.height());
                image.getPixelWriter().setPixels(0, 0, found.width(), found.height(),
                        PixelFormat.getIntArgbInstance(), found.argb(), 0, found.width());
                picture.image = image;
                drawn.run();
            }));
        });
        return null;
    }

    /** A design by the identity of its stitches, and how it is shown. */
    private static final class Key extends WeakReference<StitchPlan> {
        private final Map<Integer, ThreadColor> threads;
        private final int milliDegrees;
        private final boolean mirrored;
        private final int hash;

        private Key(StitchPlan source, Map<Integer, ThreadColor> threads, int milliDegrees, boolean mirrored,
                    ReferenceQueue<StitchPlan> gone) {
            super(source, gone);
            this.threads = threads;
            this.milliDegrees = milliDegrees;
            this.mirrored = mirrored;
            hash = Objects.hash(System.identityHashCode(source), threads, milliDegrees, mirrored);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof Key key && get() != null && get() == key.get()
                    && milliDegrees == key.milliDegrees && mirrored == key.mirrored && threads.equals(key.threads);
        }
    }

    private static final class Picture {
        private Image image;
    }
}
