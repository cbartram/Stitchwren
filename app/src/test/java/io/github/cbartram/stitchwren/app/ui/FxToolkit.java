// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javafx.application.Platform;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * For tests of nodes. They open no window, and are skipped where the toolkit doesn't start.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class FxToolkit {
    static void start() {
        try {
            Platform.startup(() -> {
            });
        } catch (IllegalStateException e) {
            // It runs already.
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            assumeTrue(false, "JavaFX can't start here: " + e);
        }
        Platform.setImplicitExit(false);
    }

    static <T> T run(Supplier<T> work) throws Exception {
        CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                result.complete(work.get());
            } catch (Throwable t) {
                result.completeExceptionally(t);
            }
        });
        return result.get(60, TimeUnit.SECONDS);
    }
}
