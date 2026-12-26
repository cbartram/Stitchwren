// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Tells whether reading a file would first download it, as with OneDrive files that are only online. Asking for the
 * attributes downloads nothing.
 *
 * <p>Only Windows says so to Java. A Mac marks such files with a flag that Java can't read, so there they are read
 * like any other file.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class CloudFiles {
    private static final int OFFLINE = 0x1000;
    private static final int RECALL_ON_OPEN = 0x40000;
    private static final int RECALL_ON_DATA_ACCESS = 0x400000;
    private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");

    static boolean onlyOnline(Path file) throws IOException {
        if (!WINDOWS) {
            return false;
        }
        // The attributes of all of Windows are known to the Java for Windows, though its documentation leaves them out.
        int attributes = Files.isSymbolicLink(file)
                ? (int) Files.getAttribute(file, "dos:attributes")
                : (int) Files.getAttribute(file, "dos:attributes", LinkOption.NOFOLLOW_LINKS);
        return onlyOnline(attributes);
    }

    static boolean onlyOnline(int attributes) {
        return (attributes & (OFFLINE | RECALL_ON_OPEN | RECALL_ON_DATA_ACCESS)) != 0;
    }
}
