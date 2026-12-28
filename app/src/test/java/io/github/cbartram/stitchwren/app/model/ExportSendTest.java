// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.model.ExportViewModel.Destination;
import io.github.cbartram.stitchwren.app.model.ExportViewModel.Format;
import io.github.cbartram.stitchwren.app.model.ExportViewModel.Sent;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.app.usb.EjectResult;
import io.github.cbartram.stitchwren.app.usb.Volume;
import io.github.cbartram.stitchwren.app.usb.VolumeService;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.files.Disk;
import io.github.cbartram.stitchwren.files.Prepared;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import io.github.cbartram.stitchwren.wifi.Certificate;
import io.github.cbartram.stitchwren.wifi.Failure;
import io.github.cbartram.stitchwren.wifi.SendProgress;
import io.github.cbartram.stitchwren.wifi.SendResult;
import io.github.cbartram.stitchwren.wifi.search.MachineSender;
import io.github.cbartram.stitchwren.wifi.search.RememberedMachine;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExportSendTest {
    private static final RememberedMachine MACHINE = machine("192.168.1.50", "Sewing room", "a".repeat(64));

    @TempDir
    private Path computer;

    private final DesignViewModel designs = new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run);
    private final MachineViewModel machines = new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID));
    private final RememberedMachines memory = new RememberedMachines(new SettingsStore(Optional.empty()));
    private final Queue<Runnable> waitingToSend = new ArrayDeque<>();
    private boolean holdSends;
    private final Executor sending = work -> {
        if (holdSends) {
            waitingToSend.add(work);
        } else {
            work.run();
        }
    };
    private final Queue<Runnable> checks = new ArrayDeque<>();
    private boolean holdChecks;
    private final Executor background = work -> {
        if (holdChecks) {
            checks.add(work);
        } else {
            work.run();
        }
    };
    /** What the fake sender was given. */
    private final List<Prepared> given = new ArrayList<>();
    private Function<SendProgress, SendResult> answer = _ -> accepted();
    private boolean searchAgain;
    private final ExportViewModel export = new ExportViewModel(designs, machines, new NoDrives(), Disk.system(),
            background, Runnable::run, Runnable::run,
            new ExportViewModel.Wireless(memory, (machine, design, progress) -> {
                given.add(design);
                return new MachineSender.Delivery(answer.apply(progress), searchAgain);
            }, sending));

    @BeforeEach
    void remember() {
        memory.remember(MACHINE);
    }

    @Test
    void withoutADriveTheMachineIsChosenAndNothingIsContacted() throws Exception {
        open(square(0));

        export.start();
        assertThat(export.destinationProperty().get()).isNull();
        export.showDrives(List.of());

        assertThat(export.destinationProperty().get()).isEqualTo(new Destination.Machine(MACHINE));
        assertThat(export.canSaveProperty().get()).isTrue();
        assertThat(given).isEmpty();
    }

    @Test
    void aDriveThatIsThereStaysTheFirstChoice() throws Exception {
        open(square(0));
        export.start();

        export.showDrives(List.of(stick()));

        assertThat(export.destinationProperty().get()).isEqualTo(new Destination.Drive(stick()));
    }

    @Test
    void aDriveThatIsPluggedInLaterChangesNothingAndNoneThatLeavesGivesWayToTheMachine() throws Exception {
        open(square(0));
        export.start();
        export.showDrives(List.of());

        export.showDrives(List.of(stick()));
        assertThat(export.destinationProperty().get()).isEqualTo(new Destination.Machine(MACHINE));

        export.start();
        export.showDrives(List.of(stick()));
        export.showDrives(List.of());
        assertThat(export.destinationProperty().get()).isNull();
    }

    @Test
    void lookingForTheMachineAndGivingUpLeavesTheDriveChosen() throws Exception {
        open(square(0));
        export.start();
        export.showDrives(List.of(stick()));

        export.lookForMachine(() -> false);
        export.lookForMachine(() -> {
            memory.forget();
            return false;
        });
        export.lookForMachine(() -> {
            memory.remember(machine("192.168.1.77", "Sewing room", MACHINE.fingerprint()));
            return false;
        });

        assertThat(export.destinationProperty().get()).isEqualTo(new Destination.Drive(stick()));
    }

    @Test
    void forgettingOrANewAddressLeavesAFolderChosen() throws Exception {
        open(square(0));
        export.start();
        export.select(new Destination.Folder(computer));

        memory.remember(machine("192.168.1.77", "Sewing room", MACHINE.fingerprint()));
        memory.forget();

        assertThat(export.destinationProperty().get()).isEqualTo(new Destination.Folder(computer));
    }

    @Test
    void aMachineThatWasPickedAndConfirmedIsTaken() throws Exception {
        open(square(0));
        export.start();
        export.showDrives(List.of(stick()));
        RememberedMachine other = machine("192.168.1.60", "Other", "b".repeat(64));

        export.lookForMachine(() -> {
            memory.remember(other);
            return true;
        });

        assertThat(export.destinationProperty().get()).isEqualTo(new Destination.Machine(other));
        assertThat(given).isEmpty();
    }

    private Volume stick() {
        return new Volume("1", "STICK", computer, "FAT32", 100, 50);
    }

    @Test
    void sentMeansAcceptedAndNeverSaved() throws Exception {
        ready(square(0));

        export.save();

        assertThat(export.sentProperty().get().kind()).isEqualTo(Sent.Kind.ACCEPTED);
        assertThat(export.sentProperty().get().message()).contains("accepted rose.pes").contains("32770.PES")
                .doesNotContainIgnoringCase("saved").doesNotContainIgnoringCase("compared");
        assertThat(export.savedProperty().get()).isNull();
        assertThat(export.busyProperty().get()).isFalse();
    }

    @Test
    void aChangedDesignThatWasOnlySentStaysUnsaved() throws Exception {
        ready(square(70));
        assertThat(designs.applyFix(export.findingsProperty().get().getFirst(), export.checkedPlan())).isTrue();

        export.save();

        assertThat(export.sentProperty().get().message()).contains("changes are not on this computer")
                .endsWith("To keep them, save to a USB drive or a folder.");
        assertThat(designs.unsavedChanges()).isPresent();
    }

    @Test
    void whatWasAcceptedGoesAgainOnlyAfterAskingForIt() throws Exception {
        ready(square(0));
        export.save();

        assertThat(export.canSaveProperty().get()).isFalse();
        assertThat(export.heldProperty().get()).contains("already accepted");
        export.save();
        export.nameProperty().set("other");
        export.save();
        assertThat(given).hasSize(1);

        export.allowSendingAgain();
        assertThat(given).hasSize(1);
        export.save();
        assertThat(given).hasSize(2);
    }

    @Test
    void noAnswerAndAMachineThatIsGoneSayWhyAndOfferToSearch() throws Exception {
        ready(square(0));
        searchAgain = true;
        answer = _ -> new SendResult.NotSent(new Failure.NotReached("java.net.ConnectException"));

        export.save();

        Sent sent = export.sentProperty().get();
        assertThat(sent.kind()).isEqualTo(Sent.Kind.NOT_SENT);
        assertThat(sent.message()).contains("wasn't sent").contains("switched on").contains("Find my machine")
                .doesNotContain("address").doesNotContain("Exception");
        assertThat(sent.searchAgain()).isTrue();
        assertThat(export.canSaveProperty().get()).isTrue();

        answer = _ -> new SendResult.NotSent(new Failure.Refused(MachineSender.OTHER_MACHINE));
        export.save();
        assertThat(export.sentProperty().get().message()).contains("Another machine or device");
    }

    @Test
    void noRoomSaysToDeleteDesigns() throws Exception {
        ready(square(0));
        answer = _ -> new SendResult.NotSent(new Failure.NoRoom(20, 10));

        export.save();

        assertThat(export.sentProperty().get().message()).contains("no room").contains("Delete designs");
    }

    @Test
    void aBreakInTheMiddleSaysThatNobodyKnowsAndIsNotOneKeyFromASecondSend() throws Exception {
        ready(square(0));
        answer = progress -> {
            progress.sending(10, 100);
            return new SendResult.Uncertain("java.net.SocketException: secret");
        };

        export.save();

        assertThat(export.sentProperty().get().kind()).isEqualTo(Sent.Kind.UNCERTAIN);
        assertThat(export.sentProperty().get().message()).contains("may or may not be")
                .containsIgnoringCase("before you send it again").contains("would have another name there")
                .doesNotContain("secret");
        assertThat(export.canSaveProperty().get()).isFalse();

        export.stop();
        export.start();
        export.chooseMachine();
        export.save();
        assertThat(given).hasSize(1);
        assertThat(export.heldProperty().get()).contains("may already be");
        export.select(new Destination.Folder(computer));
        assertThat(export.canSaveProperty().get()).isTrue();
        assertThat(export.heldProperty().get()).isEmpty();
    }

    @Test
    void aFaultOfTheProgramWhileSendingLeavesItOpen() throws Exception {
        ready(square(0));
        answer = _ -> {
            throw new IllegalStateException("secret");
        };

        export.save();

        assertThat(export.sentProperty().get().kind()).isEqualTo(Sent.Kind.UNCERTAIN);
        assertThat(export.busyProperty().get()).isFalse();
    }

    @Test
    void aDesignWithAnErrorIsNeverSent() throws Exception {
        ready(square(70));

        export.save();
        export.allowSendingAgain();
        export.save();
        export.formatProperty().set(Format.DST);
        export.save();

        assertThat(export.canSaveProperty().get()).isFalse();
        assertThat(given).isEmpty();
    }

    @Test
    void nothingIsSentWhileAChangeIsStillChecked() throws Exception {
        ready(square(0));
        holdChecks = true;

        export.nameProperty().set("other");
        export.save();
        assertThat(given).isEmpty();
        checks.remove().run();
        export.save();

        assertThat(given).singleElement().satisfies(design -> assertThat(design.fileName()).isEqualTo("other.pes"));
    }

    @Test
    void theMachineGetsPesAlsoWhenDstWasChosenForADrive() throws Exception {
        open(square(0));
        export.start();
        export.formatProperty().set(Format.DST);

        export.chooseMachine();

        assertThat(export.fileNameProperty().get()).isEqualTo("rose.pes");
        export.save();
        assertThat(given).singleElement()
                .satisfies(design -> assertThat(design.codec()).isInstanceOf(PesCodec.class));
        export.select(new Destination.Folder(computer));
        assertThat(export.fileNameProperty().get()).isEqualTo("rose.dst");
    }

    @Test
    void onlyOneSendRunsAndTheAppStaysOpenForIt() throws Exception {
        ready(square(0));
        holdSends = true;
        List<String> shown = new ArrayList<>();

        export.save();
        export.save();
        export.noAnswer();

        assertThat(waitingToSend).hasSize(1);
        assertThat(export.mayLeave(() -> shown.add("step"))).isFalse();
        assertThat(shown).hasSize(1);
        assertThat(export.stuckProperty().get()).isFalse();
    }

    @Test
    void stoppingBeforeTheSendStartsContactsNothing() throws Exception {
        ready(square(0));
        holdSends = true;
        export.save();

        export.cancel();
        waitingToSend.remove().run();

        assertThat(given).isEmpty();
        assertThat(export.sentProperty().get().message()).isEqualTo("You stopped it, so rose.pes wasn't sent.");
        assertThat(export.canSaveProperty().get()).isTrue();
    }

    @Test
    void stoppingSaysWhatCameOfTheSend() throws Exception {
        ready(square(0));
        answer = progress -> {
            export.cancel();
            assertThat(Thread.interrupted()).isTrue();
            return new SendResult.NotSent(new Failure.NotReached("interrupted"));
        };

        export.save();
        assertThat(export.sentProperty().get().message()).startsWith("You stopped it");

        answer = progress -> {
            export.cancel();
            Thread.interrupted();
            assertThat(progress.mayUpload()).isFalse();
            return new SendResult.NotSent(new Failure.Refused("stopped"));
        };
        export.save();

        assertThat(export.sentProperty().get().message()).isEqualTo("You stopped it, so rose.pes wasn't sent.");
    }

    @Test
    void afterTheYesToTheUploadAStopDoesNothing() throws Exception {
        ready(square(0));
        answer = progress -> {
            assertThat(progress.mayUpload()).isTrue();
            assertThat(export.cancellableProperty().get()).isFalse();
            export.cancel();
            assertThat(Thread.currentThread().isInterrupted()).isFalse();
            return accepted();
        };

        export.save();

        assertThat(export.sentProperty().get().message()).startsWith("The machine accepted rose.pes.");
    }

    @Test
    void theNameThatTheMachineGaveStandsAloneWithoutAnExample() throws Exception {
        ready(square(0));
        answer = _ -> new SendResult.Accepted(Optional.of("32801.PES"),
                new Certificate("a".repeat(64), "CN=x", Certificate.Seen.UNCHANGED, Optional.empty()));

        export.save();

        assertThat(export.sentProperty().get().message()).contains("look for 32801.PES").doesNotContain("32770")
                .contains("may be gone after the machine was switched off");
    }

    @Test
    void withoutItsNameTheMessageSaysThatItHasAnotherOneAndWhereToLook() throws Exception {
        ready(square(0));
        answer = _ -> new SendResult.Accepted(Optional.empty(),
                new Certificate("a".repeat(64), "CN=x", Certificate.Seen.UNCHANGED, Optional.empty()));

        export.save();

        assertThat(export.sentProperty().get().message()).isEqualTo("The machine accepted rose.pes. It has another "
                + "name there, which may look like 32770.PES. Look among the designs that came over the wireless "
                + "network. It may be gone after the machine was switched off.");
    }

    @Test
    void notKnowingStaysSaidWhenTheMachineIsFoundElsewhereAndTheDialogOpensAgain() throws Exception {
        ready(square(0));
        searchAgain = true;
        answer = _ -> new SendResult.Uncertain("x");
        export.save();
        Sent open = export.sentProperty().get();

        memory.remember(machine("192.168.1.77", "Sewing room", MACHINE.fingerprint()));
        assertThat(export.sentProperty().get()).isEqualTo(open);

        export.stop();
        export.start();
        assertThat(export.sentProperty().get()).isEqualTo(open);
        export.chooseMachine();
        export.select(new Destination.Folder(computer));
        assertThat(export.sentProperty().get()).isEqualTo(open);

        export.chooseMachine();
        export.allowSendingAgain();
        export.stop();
        export.start();
        assertThat(export.sentProperty().get()).isNull();
    }

    @Test
    void notKnowingStaysUntilAnotherDesignIsOpened() throws Exception {
        ready(square(0));
        answer = _ -> new SendResult.Uncertain("x");
        export.save();
        Sent open = export.sentProperty().get();

        export.select(new Destination.Folder(computer));
        export.chooseMachine();
        memory.forget();
        assertThat(export.sentProperty().get()).isEqualTo(open);

        designs.open(Files.write(computer.resolve("daisy.pes"),
                new PesCodec().write(square(3), new WriteOptions("x"))));
        assertThat(export.sentProperty().get()).isNull();
    }

    @Test
    void whatEndedWhileTheDialogWasGoneIsSaidWhenItOpensAgain() throws Exception {
        ready(square(0));
        holdSends = true;
        export.save();

        export.stop();
        waitingToSend.remove().run();
        export.start();

        assertThat(export.sentProperty().get().kind()).isEqualTo(Sent.Kind.ACCEPTED);
        export.stop();
        export.start();
        assertThat(export.sentProperty().get()).isNull();
    }

    @Test
    void openingAgainWhileASendRunsKeepsIt() throws Exception {
        ready(square(0));
        holdSends = true;
        export.save();

        export.stop();
        export.start();

        assertThat(export.busyProperty().get()).isTrue();
        assertThat(export.destinationProperty().get()).isEqualTo(new Destination.Machine(MACHINE));
        waitingToSend.remove().run();
        assertThat(export.sentProperty().get().kind()).isEqualTo(Sent.Kind.ACCEPTED);
    }

    @Test
    void aDesignThatIsOpenedWhileTheWindowIsUpIsNotOneKeyFromBeingSent() throws Exception {
        ready(square(0));

        designs.open(Files.write(computer.resolve("daisy.pes"),
                new PesCodec().write(square(3), new WriteOptions("x"))));

        assertThat(export.destinationProperty().get()).isNull();
        assertThat(export.canSaveProperty().get()).isFalse();
        export.save();
        assertThat(given).isEmpty();
    }

    @Test
    void aRefusalThatCameTooLateToBeSureSaysToLookFirst() throws Exception {
        ready(square(0));
        answer = _ -> new SendResult.Uncertain("the machine answered HTTP 400", true);

        export.save();

        assertThat(export.sentProperty().get().kind()).isEqualTo(Sent.Kind.UNCERTAIN);
        assertThat(export.sentProperty().get().message()).contains("refusal").contains("look on the machine")
                .doesNotContain("400");
        assertThat(export.canSaveProperty().get()).isFalse();
    }

    @Test
    void nothingLeavesOnceTheDialogIsClosed() throws Exception {
        ready(square(0));

        export.stop();
        assertThat(export.canSaveProperty().get()).isFalse();
        open(square(3));
        export.save();

        assertThat(given).isEmpty();
    }

    @Test
    void theSameMachineWithANewCertificateStillHoldsTheDesignBack() throws Exception {
        ready(square(0));
        answer = _ -> new SendResult.Uncertain("x");
        export.save();

        memory.remember(machine("192.168.1.50", "Sewing room", "b".repeat(64)));

        assertThat(export.canSaveProperty().get()).isFalse();
    }

    @Test
    void notKnowingStaysSaidWhileThePersonGoesOn() throws Exception {
        ready(square(0));
        answer = _ -> new SendResult.Uncertain("x");
        export.save();

        export.nameProperty().set("other");
        machines.unitProperty().set(LengthUnit.INCHES);

        assertThat(export.sentProperty().get().kind()).isEqualTo(Sent.Kind.UNCERTAIN);
    }

    @Test
    void onceTheDesignIsOnItsWayItCantBeStopped() throws Exception {
        ready(square(0));
        List<String> steps = new ArrayList<>();
        answer = progress -> {
            progress.asking();
            assertThat(export.cancellableProperty().get()).isTrue();
            assertThat(progress.mayUpload()).isTrue();
            progress.sending(0, 100);
            steps.add(export.runningProperty().get().title() + export.progressProperty().get());
            export.cancel();
            progress.sending(100, 100);
            steps.add(export.runningProperty().get().title() + export.progressProperty().get());
            assertThat(export.cancellableProperty().get()).isFalse();
            assertThat(Thread.currentThread().isInterrupted()).isFalse();
            return accepted();
        };

        export.save();

        assertThat(steps).containsExactly("Sending…0.0", "Waiting for the machine…-1.0");
        assertThat(export.sentProperty().get().kind()).isEqualTo(Sent.Kind.ACCEPTED);
    }

    @Test
    void takesOverTheMachineThatWasFoundAndForgetsAForgottenOne() throws Exception {
        ready(square(0));
        RememberedMachine moved = machine("192.168.1.77", "Sewing room", MACHINE.fingerprint());

        memory.remember(moved);
        assertThat(export.destinationProperty().get()).isEqualTo(new Destination.Machine(moved));
        assertThat(export.canSaveProperty().get()).isTrue();

        memory.forget();
        assertThat(export.destinationProperty().get()).isNull();
        export.chooseMachine();
        export.save();
        assertThat(given).isEmpty();
    }

    private void ready(StitchPlan plan) throws Exception {
        open(plan);
        export.start();
        export.chooseMachine();
    }

    private void open(StitchPlan plan) throws Exception {
        designs.open(Files.write(computer.resolve("rose.pes"), new PesCodec().write(plan, new WriteOptions("x"))));
    }

    private static SendResult accepted() {
        return new SendResult.Accepted(Optional.of("32770.PES"),
                new Certificate("a".repeat(64), "CN=x", Certificate.Seen.UNCHANGED, Optional.empty()));
    }

    static RememberedMachine machine(String address, String name, String fingerprint) {
        return new RememberedMachine(address, "FAKE0001", name, "56", fingerprint, OptionalDouble.of(100),
                OptionalDouble.of(100));
    }

    static StitchPlan square(double left) {
        List<Command> commands = new ArrayList<>();
        commands.add(new Command.Jump(new Point(left, 0)));
        for (int i = 0; i < 20; i++) {
            commands.add(new Command.Stitch(new Point(left + i % 2 * 5, i * 0.5)));
        }
        return new StitchPlan(List.of(new StitchBlock(PecPalette.threads().get(4), commands)));
    }

    static final class NoDrives implements VolumeService {
        @Override
        public List<Volume> drives() {
            return List.of();
        }

        @Override
        public EjectResult eject(Volume volume) {
            return new EjectResult.Done();
        }

        @Override
        public Set<String> mounted() {
            return Set.of();
        }
    }
}
