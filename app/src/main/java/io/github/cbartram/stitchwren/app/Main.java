// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app;

import io.github.cbartram.stitchwren.wifi.MachineClient;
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
        // java.awt.headless stays unset. AWT only starts with the first print, and in headless mode JavaFX 25 would say
        // that the print dialog was accepted without showing it. Setting it later doesn't work, because
        // GraphicsEnvironment remembers the first answer. --smoke checks that AWT starts beside JavaFX.
        // Has to come before anything sets up TLS, or no machine can be reached in this run.
        if (!MachineClient.prepareEncryption()) {
            System.getLogger(Main.class.getName())
                    .log(System.Logger.Level.WARNING, "Java can't use the encryption of the machine");
        }
        Application.launch(StitchwrenApp.class, args);
    }
}
