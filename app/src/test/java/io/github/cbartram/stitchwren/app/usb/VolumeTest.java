// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class VolumeTest {
    @ParameterizedTest
    @CsvSource({"FAT32, 16000000000, false", "FAT32, 64000000000, true", "exFAT, 16000000000, true"})
    void hintsAtDrivesThatTheMachineMightNotRead(String fileSystem, long size, boolean hint) {
        Volume volume = new Volume("id", "name", Path.of("x"), fileSystem, size, 0);

        assertThat(volume.hint().isPresent()).isEqualTo(hint);
    }
}
