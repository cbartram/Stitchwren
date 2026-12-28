// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** A machine that says no before it has read the whole design, which a fake can't do reliably over a socket. */
class VerdictTest {
    private static final MachineRequests.Request REQUEST =
            new MachineRequests.Request("POST / HTTP/1.1\r\n\r\n", new byte[100], "");

    private static final OutputStream BREAKS = new OutputStream() {
        @Override
        public void write(int b) throws IOException {
            throw new IOException("broken pipe");
        }
    };

    private static InputStream answer(String status) {
        return new ByteArrayInputStream(("HTTP/1.1 " + status + "\r\nContent-Length: 0\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII));
    }

    @Test
    void aRefusalBeforeTheWholeDesignLeavesItOpen() throws IOException {
        Connection.Exchange exchange = Connection.converse(REQUEST, BREAKS, answer("403 Forbidden"), SendProgress.NONE);

        assertThat(exchange.sentWhole()).isFalse();
        assertThat(MachineClient.notAccepted(exchange)).hasValueSatisfying(result -> assertThat(result)
                .isInstanceOfSatisfying(SendResult.Uncertain.class, open -> {
                    assertThat(open.refused()).isTrue();
                    assertThat(open.detail()).contains("403").contains("before it had the whole design");
                }));
    }

    @Test
    void anythingElseBeforeTheWholeDesignIsNoAnswer() {
        assertThatThrownBy(() -> Connection.converse(REQUEST, BREAKS, answer("204 No Content"), SendProgress.NONE))
                .hasMessage("broken pipe");
    }

    @Test
    void theSameRefusalAfterTheWholeDesignLeavesItOpen() throws IOException {
        Connection.Exchange exchange =
                Connection.converse(REQUEST, OutputStream.nullOutputStream(),
                        answer("403 Forbidden"), SendProgress.NONE);

        assertThat(MachineClient.notAccepted(exchange))
                .hasValueSatisfying(result -> assertThat(result).isInstanceOfSatisfying(SendResult.Uncertain.class,
                        open -> assertThat(open.refused()).isTrue()));
    }

    @Test
    void aTimeLimitOrAFaultOfTheMachineIsNoRefusal() throws IOException {
        for (String status : new String[] {"408 Request Timeout", "500 Internal Server Error"}) {
            Connection.Exchange exchange = Connection.converse(REQUEST, OutputStream.nullOutputStream(),
                    answer(status), SendProgress.NONE);

            assertThat(MachineClient.notAccepted(exchange)).hasValueSatisfying(result -> assertThat(result)
                    .isInstanceOfSatisfying(SendResult.Uncertain.class,
                            open -> assertThat(open.refused()).isFalse()));
        }
    }
}
