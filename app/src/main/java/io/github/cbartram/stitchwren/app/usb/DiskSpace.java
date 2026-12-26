// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** How much a volume holds and how much of it is free. */
@FunctionalInterface
interface DiskSpace {
    Space of(Path path) throws IOException;

    record Space(long size, long free) {
    }

    /** Asks the file system, and gives up after a few seconds. */
    static DiskSpace ofFileStore() {
        Duration timeout = Duration.ofSeconds(5);
        return path -> {
            FutureTask<Space> task = new FutureTask<>(() -> {
                FileStore store = Files.getFileStore(path);
                return new Space(store.getTotalSpace(), store.getUsableSpace());
            });
            Thread.ofPlatform().daemon().name("disk-space").start(task);
            try {
                return task.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Interrupted while asking for the size of a drive");
            } catch (ExecutionException | TimeoutException e) {
                throw new IOException("Couldn't get the size of a drive", e);
            }
        };
    }
}
