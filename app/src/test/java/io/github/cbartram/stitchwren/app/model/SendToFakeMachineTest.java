// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.model.ExportViewModel.Destination;
import io.github.cbartram.stitchwren.app.model.ExportViewModel.Sent;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.app.watch.WatchViewModel;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.files.Disk;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import io.github.cbartram.stitchwren.wifi.FakeMachine;
import io.github.cbartram.stitchwren.wifi.FakeMachine.Behavior;
import io.github.cbartram.stitchwren.wifi.FakeMachine.Step;
import io.github.cbartram.stitchwren.wifi.Loopback;
import io.github.cbartram.stitchwren.wifi.SendProgress;
import io.github.cbartram.stitchwren.wifi.search.MachineSender;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** From the view model to a fake machine on this computer, with the sender and the threads that the app uses. */
@Timeout(60)
class SendToFakeMachineTest {
    @TempDir
    private Path computer;

    private final FakeMachine fake = new FakeMachine();
    /** What the user interface thread has to run. */
    private final BlockingQueue<Runnable> window = new LinkedBlockingQueue<>();
    private final ExecutorService sending = Executors.newThreadPerTaskExecutor(Thread.ofVirtual().factory());
    private final DesignViewModel designs = new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run);
    private final RememberedMachines memory = new RememberedMachines(new SettingsStore(Optional.empty()));
    private ExportViewModel export;

    @AfterEach
    void stop() throws IOException {
        sending.shutdownNow();
        fake.close();
    }

    @Test
    void theBytesThatArriveAreThoseThatAreSavedIntoAFolder() throws Exception {
        ready(Duration.ofSeconds(20));

        send();

        assertThat(export.sentProperty().get().kind()).isEqualTo(Sent.Kind.ACCEPTED);
        Path folder = Files.createDirectory(computer.resolve("folder"));
        export.select(new Destination.Folder(folder));
        export.save();
        assertThat(fake.designs()).singleElement().isEqualTo(Files.readAllBytes(folder.resolve("rose.pes")));
    }

    @Test
    void aLayoutArrivesWithItsLocksAndTrims() throws Exception {
        ready(Duration.ofSeconds(20));
        designs.add(List.of(Files.write(computer.resolve("leaf.pes"),
                new PesCodec().write(ExportSendTest.square(0), new WriteOptions("y")))));
        // The dialog is opened again, for the layout that is there now.
        export.start();
        export.chooseMachine();
        while (!window.isEmpty()) {
            window.remove().run();
        }
        StitchPlan plan = designs.planProperty().get();
        assertThat(plan.blocks()).anySatisfy(block -> assertThat(block.locks()).isNotEmpty());

        send();

        Path folder = Files.createDirectory(computer.resolve("folder"));
        export.select(new Destination.Folder(folder));
        export.save();
        try (var saved = Files.list(folder)) {
            assertThat(fake.designs()).singleElement().isEqualTo(Files.readAllBytes(saved.findFirst().orElseThrow()));
        }
        StitchPlan arrived = new PesCodec().read(ByteBuffer.wrap(fake.designs().getFirst())).plan();
        assertThat(arrived.blocks()).extracting(StitchBlock::commands)
                .containsExactlyElementsOf(plan.blocks().stream().map(StitchBlock::commands).toList());
    }

    @Test
    void theWholeDesignArrivesWhileOnlyAPartIsWatched() throws Exception {
        ready(Duration.ofSeconds(20));
        WatchViewModel watch = new WatchViewModel(designs.planProperty(), designs.documentProperty());
        watch.moveTo(watch.stitches() / 2);
        watch.toggle(WatchViewModel.Direction.FORWARD);
        assertThat(watch.watching()).isTrue();

        send();

        StitchPlan arrived = new PesCodec().read(ByteBuffer.wrap(fake.designs().getFirst())).plan();
        assertThat(arrived.stitchCount()).isEqualTo(designs.planProperty().get().stitchCount());
    }

    @Test
    void aMachineWithoutRoomGetsNothing() throws Exception {
        ready(Duration.ofSeconds(20));
        fake.free(10);

        send();

        assertThat(export.sentProperty().get().message()).contains("no room");
        assertThat(fake.designs()).isEmpty();
    }

    @Test
    void aMachineThatDoesntAnswerGetsNothing() throws Exception {
        ready(Duration.ofSeconds(2));
        fake.on(Step.INFO, Behavior.SILENT);

        send();

        assertThat(export.sentProperty().get().kind()).isEqualTo(Sent.Kind.NOT_SENT);
        assertThat(fake.designs()).isEmpty();
    }

    @Test
    void aBreakAfterTheDesignLeftSaysThatNobodyKnows() throws Exception {
        ready(Duration.ofSeconds(20));
        fake.on(Step.UPLOAD, Behavior.DROP);

        send();

        assertThat(export.sentProperty().get().kind()).isEqualTo(Sent.Kind.UNCERTAIN);
        assertThat(export.canSaveProperty().get()).isFalse();
    }

    @Test
    void aMachineThatIsGoneIsOfferedToBeSearched() throws Exception {
        ready(Duration.ofSeconds(5));
        fake.close();

        send();

        assertThat(export.sentProperty().get().kind()).isEqualTo(Sent.Kind.NOT_SENT);
        assertThat(export.sentProperty().get().searchAgain()).isTrue();
    }

    @Test
    void stoppingWhileTheMachineIsAskedEndsAtOnce() throws Exception {
        ready(Duration.ofSeconds(50));
        fake.on(Step.STATUS, Behavior.SILENT);
        export.save();
        while (fake.requests().size() < 3) {
            Thread.sleep(10);
        }
        long before = System.nanoTime();

        export.cancel();
        finish();

        assertThat(Duration.ofNanos(System.nanoTime() - before)).isLessThan(Duration.ofSeconds(20));
        assertThat(export.sentProperty().get().message()).startsWith("You stopped it");
        assertThat(fake.designs()).isEmpty();
    }

    @Test
    void aStopAtTheLastMomentIsHonored() throws Exception {
        ready(Duration.ofSeconds(20), progress -> new Forwarding(progress) {
            @Override
            public boolean mayUpload() {
                export.cancel();
                return progress.mayUpload();
            }
        });

        send();

        assertThat(export.sentProperty().get().message()).isEqualTo("You stopped it, so rose.pes wasn't sent.");
        assertThat(fake.designs()).isEmpty();
        assertThat(fake.uploadsBegun()).isZero();
    }

    @Test
    void aStopAfterTheLastMomentIsIgnored() throws Exception {
        ready(Duration.ofSeconds(20), progress -> new Forwarding(progress) {
            @Override
            public void sending(long sent, long total) {
                export.cancel();
                progress.sending(sent, total);
            }
        });

        send();

        assertThat(export.sentProperty().get().kind()).isEqualTo(Sent.Kind.ACCEPTED);
        assertThat(export.sentProperty().get().message()).startsWith("The machine accepted");
        assertThat(fake.designs()).hasSize(1);
    }

    /** Passes everything on, so that a test can step in at one call. */
    private static class Forwarding implements SendProgress {
        private final SendProgress to;

        Forwarding(SendProgress to) {
            this.to = to;
        }

        @Override
        public void asking() {
            to.asking();
        }

        @Override
        public boolean mayUpload() {
            return to.mayUpload();
        }

        @Override
        public void sending(long sent, long total) {
            to.sending(sent, total);
        }

        @Override
        public void waiting() {
            to.waiting();
        }
    }

    private void ready(Duration patience) throws Exception {
        ready(patience, UnaryOperator.identity());
    }

    private void ready(Duration patience, UnaryOperator<SendProgress> between) throws Exception {
        MachineSender sender = Loopback.sender(fake, patience);
        memory.remember(ExportSendTest.machine("192.168.1.50", "Fake", Loopback.fingerprint(fake)));
        export = new ExportViewModel(designs, new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID)),
                new ExportSendTest.NoDrives(), Disk.system(), Runnable::run, Runnable::run, window::add,
                new ExportViewModel.Wireless(memory, (machine, design, progress) ->
                        sender.send(machine, design, between.apply(progress)), sending));
        designs.open(Files.write(computer.resolve("rose.pes"),
                new PesCodec().write(ExportSendTest.square(0), new WriteOptions("x"))));
        export.start();
        export.chooseMachine();
        // The checks hand their results to the user interface too.
        while (!window.isEmpty()) {
            window.remove().run();
        }
        assertThat(export.canSaveProperty().get()).isTrue();
    }

    private void send() throws InterruptedException {
        export.save();
        finish();
    }

    /** Runs what the send hands to the user interface, until it is over. */
    private void finish() throws InterruptedException {
        while (export.busyProperty().get()) {
            Runnable next = window.poll(40, TimeUnit.SECONDS);
            assertThat(next).isNotNull();
            next.run();
        }
    }
}
