// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * Each check runs in a Java of its own, since Java sets up its encryption once for the whole program.
 */
class OldEncryptionTest {
    @Test
    void otherConnectionsDoNotGetTheOldEncryption() throws Exception {
        assertThat(run("others")).contains(
                "machine client: Answered",
                "default context: handshake_failure",
                "own context: handshake_failure",
                "http client with default context: handshake_failure",
                "http client with own context: handshake_failure",
                "https url connection: handshake_failure",
                "offered by default: none");
    }

    @Test
    void theOtherSuitesStayAsJavaHasThem() throws Exception {
        String untouched = run("defaults");
        String changed = run("defaultsAfter");

        assertThat(untouched).contains("TLS_AES_256_GCM_SHA384");
        assertThat(changed).isEqualTo(untouched);
    }

    @Test
    void saysSoWhenJavaHadSetUpItsTlsBefore() throws Exception {
        assertThat(run("tooLate")).contains("machine client: EncryptionUnavailable");
    }

    private static String run(String check) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "-cp",
                System.getProperty("java.class.path"), EncryptionCheck.class.getName(), check)
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes());
        assertThat(process.waitFor(60, TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).as(output).isZero();
        return output.replace("\r", "");
    }
}
