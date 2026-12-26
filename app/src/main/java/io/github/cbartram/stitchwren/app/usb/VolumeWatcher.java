// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Tells a listener which drives there are, at the start and whenever that changes. It looks at what is mounted every
 * two seconds and lists the drives when that differs, and every half minute in any case. When something that is mounted
 * couldn't be asked, it lists again after 2 seconds, then after 4, 8 and 16, and then every half minute.
 *
 * <p>The listener is called on a background thread, one call at a time. A JavaFX user moves to the JavaFX thread with
 * {@code Platform.runLater}. While the drives can't be listed, the listener isn't called and the watcher keeps trying.
 */
public final class VolumeWatcher implements AutoCloseable {
    private static final Duration INTERVAL = Duration.ofSeconds(2);
    private static final int LOOKS_BETWEEN_LISTS = 15;
    private static final System.Logger LOG = System.getLogger(VolumeWatcher.class.getName());

    private final VolumeService service;
    private final Consumer<List<Volume>> listener;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("volume-watcher").factory());
    private volatile boolean closed;
    private Set<String> mounted;
    private List<Volume> drives;
    private int looks;
    private int due = LOOKS_BETWEEN_LISTS;
    private int misses;

    VolumeWatcher(VolumeService service, Consumer<List<Volume>> listener) {
        this.service = service;
        this.listener = listener;
    }

    public static VolumeWatcher start(VolumeService service, Consumer<List<Volume>> listener) {
        VolumeWatcher watcher = new VolumeWatcher(service, listener);
        watcher.executor.scheduleWithFixedDelay(watcher::look, 0, INTERVAL.toMillis(), TimeUnit.MILLISECONDS);
        return watcher;
    }

    /** Lists the drives again soon, such as after an eject. */
    public void refresh() {
        try {
            executor.execute(() -> {
                mounted = null;
                look();
            });
        } catch (RejectedExecutionException e) {
            LOG.log(System.Logger.Level.DEBUG, "The watcher is closed", e);
        }
    }

    /** Stops watching. A call of the listener that is running may still finish. */
    @Override
    public void close() {
        closed = true;
        executor.shutdownNow();
    }

    /** One look. Only the watcher's own thread and tests call it. */
    void look() {
        try {
            Set<String> now = service.mounted();
            if (!now.equals(mounted)) {
                misses = 0;
            } else if (++looks < due) {
                return;
            }
            mounted = null;
            RetryingVolumeService.Listing listing = service instanceof RetryingVolumeService retrying
                    ? retrying.listing()
                    : new RetryingVolumeService.Listing(service.drives(), true);
            List<Volume> found = List.copyOf(listing.drives());
            due = listing.complete() ? LOOKS_BETWEEN_LISTS : Math.min(1 << misses, LOOKS_BETWEEN_LISTS);
            misses = listing.complete() ? 0 : Math.min(misses + 1, 4);
            mounted = now;
            looks = 0;
            if (!closed && !found.equals(drives)) {
                // Kept only afterwards, so that a list that the listener failed on is told again.
                listener.accept(found);
                drives = found;
            }
        } catch (IOException | RuntimeException e) {
            // An exception that leaves this method would end the watching for good.
            LOG.log(System.Logger.Level.WARNING, "Couldn't look for drives", e);
        }
    }
}
