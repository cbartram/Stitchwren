// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app;

import javafx.application.Application;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Starts the app. JavaFX refuses to start from the class path when the main class is itself an
 * {@link Application}, so this one isn't.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Main {
    public static void main(String[] args) {
        // Java2D only draws into images here. Without this, AWT and JavaFX compete for the main thread on a Mac.
        System.setProperty("java.awt.headless", "true");
        Application.launch(StitchwrenApp.class, args);
    }
}
