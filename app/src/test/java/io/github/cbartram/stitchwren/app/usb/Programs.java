// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Small programs that the tests of {@link ProcessRunner} start. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class Programs {
    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "echo" -> Arrays.stream(args).skip(1).forEach(System.out::println);
            case "sleep" -> Thread.sleep(60_000);
            case "hang" -> {
                startChild(Path.of(args[1]));
                Thread.sleep(60_000);
            }
            // Ends at once, while its child keeps the output open.
            case "leave" -> {
                startChild(Path.of(args[1]));
                Thread.sleep(1_000);
            }
            default -> System.exit(2);
        }
    }

    private static void startChild(Path idFile) throws IOException {
        Process child = new ProcessBuilder(java(), "-cp", location(), Programs.class.getName(), "sleep")
                .inheritIO()
                .start();
        Files.writeString(idFile, Long.toString(child.pid()));
    }

    static String java() {
        return Path.of(System.getProperty("java.home"), "bin", "java").toString();
    }

    static String location() {
        try {
            return Path.of(Programs.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        } catch (java.net.URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }
}
