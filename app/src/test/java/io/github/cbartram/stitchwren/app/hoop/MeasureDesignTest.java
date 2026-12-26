// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.hoop;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MeasureDesignTest {
    @Test
    void theDesignToMeasureCanBeWrittenForTheMachine(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("measure.pes");

        DesignFiles.write(file, MeasureDesign.create(100_000), new PesCodec(), "measure",
                MachineProfiles.load(MachineProfiles.DEFAULT_ID));

        assertThat(DesignFiles.read(file).plan().stitchCount()).isGreaterThanOrEqualTo(100_000);
    }
}
