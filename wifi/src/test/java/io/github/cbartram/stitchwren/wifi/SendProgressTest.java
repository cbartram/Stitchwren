// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import static io.github.cbartram.stitchwren.wifi.FakeMachine.ADDRESS;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.files.Prepared;
import io.github.cbartram.stitchwren.wifi.FakeMachine.Behavior;
import io.github.cbartram.stitchwren.wifi.FakeMachine.Step;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class SendProgressTest {
    private static final Timeouts SHORT =
            new Timeouts(Duration.ofSeconds(5), Duration.ofSeconds(2), Duration.ofSeconds(2));

    private final FakeMachine machine = new FakeMachine();
    private final MachineClient client = machine.client(FakeMachine.memory()).withTimeouts(SHORT);
    private final List<String> calls = new ArrayList<>();
    private final List<Long> counts = new ArrayList<>();

    @AfterEach
    void stop() throws IOException {
        machine.close();
    }

    /** Notes every call, and how many connections and uploads the machine had seen by then. */
    private class Notes implements SendProgress {
        @Override
        public void asking() {
            calls.add("asking " + machine.connections());
        }

        @Override
        public void sending(long sent, long total) {
            if (sent == 0) {
                // Time for bytes that left too early to arrive.
                sleep();
                calls.add("sending " + machine.connections() + " " + machine.uploadsBegun());
            }
            counts.add(sent);
            counts.add(total);
        }

        @Override
        public void waiting() {
            calls.add("waiting");
        }
    }

    private static void sleep() {
        try {
            Thread.sleep(300);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private SendResult send(Prepared design, SendProgress progress) {
        return client.send(ADDRESS, design, null, info -> Optional.empty(), progress);
    }

    @Test
    void hearsOfASendInOrderAndBeforeTheFirstByte() {
        SendResult result = send(Designs.good(), new Notes());

        assertThat(result).isInstanceOf(SendResult.Accepted.class);
        // Info and status came first. The third connection is open and nothing of the design is there.
        assertThat(calls).containsExactly("asking 0", "sending 3 0", "waiting");
        long total = counts.get(1);
        assertThat(counts.getFirst()).isZero();
        assertThat(counts.get(counts.size() - 2)).isEqualTo(total);
        assertThat(machine.requests().get(2).body()).hasSize((int) total);
        assertThat(machine.uploadsBegun()).isEqualTo(1);
    }

    /** What the machine does with the question about the name, after it has the design. */
    private SendProgress afterTheDesign(Behavior behavior) {
        return new SendProgress() {
            @Override
            public void waiting() {
                machine.on(Step.STATUS, behavior);
            }
        };
    }

    @ParameterizedTest
    @CsvSource({"SILENT", "TRICKLE", "SERVER_ERROR", "GARBAGE"})
    void theNameIsAskedForOnceAndBrieflyAndChangesNothing(Behavior behavior) {
        MachineClient patient = machine.client(FakeMachine.memory()).withTimeouts(new Timeouts(
                Duration.ofSeconds(5), Duration.ofSeconds(30), Duration.ofSeconds(30), Duration.ofSeconds(1)));
        long before = System.nanoTime();

        SendResult result = patient.send(ADDRESS, Designs.good(), null, info -> Optional.empty(),
                afterTheDesign(behavior));

        assertThat(Duration.ofNanos(System.nanoTime() - before)).isLessThan(Duration.ofSeconds(15));
        assertThat(result).isInstanceOfSatisfying(SendResult.Accepted.class,
                accepted -> assertThat(accepted.storedAs()).isEmpty());
        // Info, status, the design and one question about the name.
        assertThat(machine.requests()).hasSize(4);
    }

    @Test
    void aFaultWhileAskingForTheNameLeavesItAccepted() {
        boolean[] sent = {false};
        MachineClient faulty = client.withTrace(line -> {
            if (sent[0] && line.startsWith("Connecting")) {
                throw new IllegalStateException("trace");
            }
        });

        SendResult result = faulty.send(ADDRESS, Designs.good(), null, info -> Optional.empty(), new SendProgress() {
            @Override
            public void waiting() {
                sent[0] = true;
            }
        });

        assertThat(result).isInstanceOf(SendResult.Accepted.class);
    }

    @Test
    void theLongestSendIsTheUploadAndTheQuestionAboutTheName() {
        assertThat(Timeouts.DEFAULT.longestFromFirstByte())
                .isEqualTo(Timeouts.DEFAULT.upload().plus(Timeouts.DEFAULT.name()));
        assertThat(Timeouts.DEFAULT.name()).isLessThanOrEqualTo(Duration.ofSeconds(10));
    }

    @ParameterizedTest
    @CsvSource({"false", "true"})
    void aNoOrAFaultAtTheLastMomentSendsNothing(boolean fails) {
        SendProgress stopping = new Notes() {
            @Override
            public boolean mayUpload() {
                calls.add("may " + machine.connections() + " " + machine.uploadsBegun());
                if (fails) {
                    throw new IllegalStateException("may");
                }
                return false;
            }
        };

        assertThat(send(Designs.good(), stopping)).isInstanceOf(SendResult.NotSent.class);
        // Asked once, when the connection for the design stood.
        assertThat(calls).containsExactly("asking 0", "may 3 0");
        assertThat(machine.uploadsBegun()).isZero();
        assertThat(machine.designs()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"STATUS, FORBIDDEN", "INFO, OTHER_DEVICE"})
    void hearsOnlyAsFarAsTheSendGets(Step step, Behavior behavior) {
        machine.on(step, behavior);

        assertThat(send(Designs.good(), new Notes())).isInstanceOf(SendResult.NotSent.class);
        assertThat(calls).containsExactly("asking 0");
        assertThat(machine.uploadsBegun()).isZero();
    }

    @ParameterizedTest
    @EnumSource(value = Behavior.class, names = {"NORMAL", "DROP", "SERVER_ERROR", "SILENT"})
    void aListenerThatThrowsChangesNothing(Behavior behavior) {
        machine.on(Step.UPLOAD, behavior);
        SendProgress throwing = new SendProgress() {
            @Override
            public void asking() {
                throw new IllegalStateException("asking");
            }

            @Override
            public void sending(long sent, long total) {
                throw new AssertionError("sending");
            }

            @Override
            public void waiting() {
                throw new IllegalStateException("waiting");
            }
        };

        SendResult result = send(Designs.good(), throwing);

        assertThat(result).isInstanceOf(
                behavior == Behavior.NORMAL ? SendResult.Accepted.class : SendResult.Uncertain.class);
        assertThat(machine.uploadsBegun()).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"NORMAL", "DROP"})
    void aListenerThatOverflowsStillGetsAResult(Behavior behavior) {
        machine.on(Step.UPLOAD, behavior);
        SendProgress overflowing = new SendProgress() {
            @Override
            public void sending(long sent, long total) {
                throw new StackOverflowError("sending");
            }

            @Override
            public void waiting() {
                throw new StackOverflowError("waiting");
            }
        };

        assertThat(send(Designs.good(), overflowing)).isInstanceOf(
                behavior == Behavior.NORMAL ? SendResult.Accepted.class : SendResult.Uncertain.class);
        assertThat(machine.uploadsBegun()).isEqualTo(1);
    }

    @Test
    void writesTheSameBytesInPiecesAsBigAsARecord() throws IOException {
        byte[] body = new byte[16384 * 3 + 5];
        for (int i = 0; i < body.length; i++) {
            body[i] = (byte) i;
        }
        List<String> events = new ArrayList<>();
        ByteArrayOutputStream wire = new ByteArrayOutputStream() {
            @Override
            public void write(byte[] bytes, int from, int length) {
                events.add("write " + length);
                super.write(bytes, from, length);
            }
        };
        SendProgress progress = new SendProgress() {
            @Override
            public void sending(long sent, long total) {
                events.add("sent " + sent);
            }

            @Override
            public void waiting() {
                events.add("waiting");
            }
        };

        Connection.converse(new MachineRequests.Request("HEAD\r\n\r\n", body, ""), wire, new ByteArrayInputStream(
                "HTTP/1.1 204 No Content\r\n\r\n".getBytes(StandardCharsets.US_ASCII)), progress);

        ByteArrayOutputStream expected = new ByteArrayOutputStream();
        expected.writeBytes("HEAD\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        expected.writeBytes(body);
        assertThat(wire.toByteArray()).isEqualTo(expected.toByteArray());
        assertThat(events).containsExactly("sent 0", "write 8", "write 16384", "sent 16384", "write 16384",
                "sent 32768", "write 16384", "sent 49152", "write 5", "sent 49157", "waiting");
    }
}
