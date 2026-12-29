// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.engine.document.Document;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SaveReviewTest {
    private static final byte[] OLD = Projects.encoded(Document.EMPTY);
    private static final byte[] OTHER = "what a folder that syncs put there".getBytes();

    @TempDir
    private Path folder;

    @Test
    void aFileThatAnotherProgramPutsThereRightAfterTheRenameStays() throws Exception {
        Path file = folder.resolve("work.stitchwren");
        Files.write(file, OLD);
        Disk syncing = new FaultyDisk(FaultyDisk.Step.NONE, FaultyDisk.Trouble.DENIED) {
            private boolean done;

            @Override
            public void rename(Path from, Path to) throws IOException {
                super.rename(from, to);
                if (!done && to.equals(file)) {
                    done = true;
                    Files.write(to, OTHER);
                }
            }
        };

        SaveResult result = ProjectFiles.save(syncing, file, OLD);

        assertThat(result).isInstanceOf(SaveResult.Unconfirmed.class);
        assertThat(folder.resolve("work.stitchwren.unchecked")).hasBinaryContent(OTHER);
        assertThat(folder.resolve("work.stitchwren.before")).hasBinaryContent(OLD);
    }

    @Test
    void whatAKilledSaveLeftBehindGoesWithTheNextSave() throws Exception {
        Path leftover = Files.write(folder.resolve("stitchwren-0000000a.tmp"), OTHER);
        Files.setLastModifiedTime(leftover, FileTime.from(Instant.now().minus(Duration.ofDays(30))));
        Path running = Files.write(folder.resolve("stitchwren-0000000b.tmp"), OTHER);

        ProjectFiles.save(Disk.system(), folder.resolve("work.stitchwren"), OLD);

        assertThat(leftover).doesNotExist();
        assertThat(running).exists();
    }
}
