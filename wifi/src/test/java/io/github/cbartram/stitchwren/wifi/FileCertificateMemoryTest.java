// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FileCertificateMemoryTest {
    @TempDir
    private Path directory;

    private static final String FIRST = "a".repeat(64);
    private static final String SECOND = "b".repeat(64);

    @Test
    void remembersAcrossStarts() {
        Path file = directory.resolve("new/certificates.properties");
        new FileCertificateMemory(file).remember("192.168.1.5", FIRST);
        new FileCertificateMemory(file).remember("fe80:0:0:0:0:0:0:1", SECOND);

        assertThat(new FileCertificateMemory(file).recall("192.168.1.5")).contains(FIRST);
        assertThat(new FileCertificateMemory(file).recall("fe80:0:0:0:0:0:0:1")).contains(SECOND);
        assertThat(new FileCertificateMemory(file).recall("10.0.0.1")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "\0\0\0\0\0\0\0\0", "not certificates at all", "# only a comment",
        "a=\\uzzzz", "192.168.1.5=abc", "<html></html>"})
    void aDamagedFileIsNotTakenForAnEmptyOne(String content) throws IOException {
        Path file = Files.writeString(directory.resolve("certificates.properties"), content);

        assertDamaged(file);
    }

    @Test
    void aFileThatIsNoTextSaysWhichAndWhatToDo() throws IOException {
        Path file = Files.write(directory.resolve("certificates.properties"), new byte[] {(byte) 0xff, (byte) 0xfe});

        assertDamaged(file);
    }

    private static void assertDamaged(Path file) {
        FileCertificateMemory memory = new FileCertificateMemory(file);

        for (ThrowingCallable call : List.<ThrowingCallable>of(() -> memory.recall("192.168.1.5"),
                () -> memory.remember("192.168.1.5", FIRST))) {
            assertThatThrownBy(call).isInstanceOf(UncheckedIOException.class)
                    .cause().hasMessageContaining(file.toString()).hasMessageContaining("Delete that file");
        }
    }

    @Test
    void twoProgramsAtOnceLoseNothing() throws Exception {
        Path file = directory.resolve("certificates.properties");
        List<Process> programs = new ArrayList<>();
        for (String name : List.of("one", "two", "three")) {
            programs.add(new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "-cp",
                    System.getProperty("java.class.path"), RememberingProgram.class.getName(), file.toString(), name)
                    .redirectErrorStream(true)
                    .start());
        }
        for (Process program : programs) {
            String output = new String(program.getInputStream().readAllBytes());
            assertThat(program.waitFor()).as(output).isZero();
        }

        FileCertificateMemory memory = new FileCertificateMemory(file);
        for (String name : List.of("one", "two", "three")) {
            for (int i = 0; i < RememberingProgram.ENTRIES; i++) {
                assertThat(memory.recall(name + i)).as(name + i).isPresent();
            }
        }
    }
}
