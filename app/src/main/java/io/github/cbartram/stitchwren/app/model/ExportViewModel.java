// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.engine.rules.HoopFit;
import io.github.cbartram.stitchwren.app.usb.EjectResult;
import io.github.cbartram.stitchwren.app.usb.Volume;
import io.github.cbartram.stitchwren.app.usb.VolumeService;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.rules.SafeNames;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.files.Disk;
import io.github.cbartram.stitchwren.files.Prepared;
import io.github.cbartram.stitchwren.files.ProjectFiles;
import io.github.cbartram.stitchwren.files.SaveResult;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import io.github.cbartram.stitchwren.wifi.search.RememberedMachine;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.ReadOnlyDoubleWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/**
 * Saving the open design to a drive or a folder, or sending it to the remembered machine. The design is checked and
 * encoded whenever something about it changes, and only those bytes can leave. Every method is called on the user
 * interface thread, and every property changes on it.
 */
public final class ExportViewModel {
    private static final String ONLY_A_PROJECT = "Only a project keeps your designs apart, so choose Save project "
            + "if you want to move them again.";
    private static final System.Logger LOG = System.getLogger(ExportViewModel.class.getName());

    /** The kinds of file, the one for Brother machines first. */
    public enum Format {
        PES("PES, for Brother machines", new PesCodec()),
        DST("DST, for other machines. It holds no colors.", new DstCodec());

        private final String title;
        private final DesignCodec codec;

        Format(String title, DesignCodec codec) {
            this.title = title;
            this.codec = codec;
        }

        public String title() {
            return title;
        }
    }

    /** Where the design goes. */
    public sealed interface Destination {
        /** How messages call the place. */
        String title();

        /** A place that files are written into. */
        sealed interface OnDisk extends Destination {
            Path path();
        }

        record Drive(Volume volume) implements OnDisk {
            @Override
            public Path path() {
                return volume.path();
            }

            @Override
            public String title() {
                return volume.name().isBlank() ? "the drive at " + volume.path() : volume.name();
            }
        }

        record Folder(Path path) implements OnDisk {
            @Override
            public String title() {
                return path.toString();
            }
        }

        record Machine(RememberedMachine machine) implements Destination {
            @Override
            public String title() {
                return MachineText.name(machine);
            }
        }
    }

    /**
     * What sending over the network needs.
     *
     * @param memory  the machine that the person picked
     * @param sending runs the sends. A send that was cancelled gets its thread interrupted
     */
    public record Wireless(RememberedMachines memory, MachineSending sender, Executor sending) {
    }

    /** How a send ended. */
    public record Sent(Kind kind, String message, boolean searchAgain) {
        public enum Kind {
            ACCEPTED("Sent"), NOT_SENT("Not sent"), UNCERTAIN("Nobody knows whether it arrived");

            private final String title;

            Kind(String title) {
                this.title = title;
            }

            public String title() {
                return title;
            }
        }
    }

    /** What the last save, or the last eject, did. */
    public record Outcome(boolean success, String message) {
    }

    /** A save, an eject or a send that runs now. */
    public record Step(String title, String message) {
    }

    /**
     * How long a save or an eject may take before the drive counts as not answering. Designs are small, so even a slow
     * drive that works is done in seconds, and an eject gives up by itself well before this.
     */
    public static final Duration LONGEST_STEP = Duration.ofMinutes(2);

    private static final String LOOKING = "Looking for USB drives…";
    private static final String KEEP_IN = " Don't pull the drive out yet.";
    private static final String ADVICE = " Eject the drive before you pull it out.";

    private record Pending(Prepared prepared, Destination.OnDisk destination, String seen) {
    }

    /**
     * A design that is on a machine, or may be.
     *
     * @param machine the serial number, which stays when the machine gets a new certificate, or else the certificate
     */
    private record OnMachine(StitchPlan plan, String machine) {
        static OnMachine of(StitchPlan plan, RememberedMachine machine) {
            return new OnMachine(plan, machine.serial().isEmpty() ? machine.fingerprint() : machine.serial());
        }
    }

    private final DesignViewModel designs;
    private final MachineViewModel machines;
    private final VolumeService volumes;
    private final Disk disk;
    private final Executor background;
    private final Executor saving;
    private final Executor userInterface;

    private final ReadOnlyObjectWrapper<List<Volume>> drives = new ReadOnlyObjectWrapper<>(this, "drives", List.of());
    private final ReadOnlyObjectWrapper<Destination> destination = new ReadOnlyObjectWrapper<>(this, "destination");
    private final ObjectProperty<Format> format = new SimpleObjectProperty<>(this, "format", Format.PES);
    private final StringProperty name = new SimpleStringProperty(this, "name", "");
    private final ReadOnlyStringWrapper fileName = new ReadOnlyStringWrapper(this, "fileName", "");
    private final ReadOnlyObjectWrapper<List<Finding>> findings =
            new ReadOnlyObjectWrapper<>(this, "findings", List.of());
    private final ReadOnlyStringWrapper checkStatus = new ReadOnlyStringWrapper(this, "checkStatus", "");
    private final ReadOnlyStringWrapper question = new ReadOnlyStringWrapper(this, "question", "");
    private final ReadOnlyObjectWrapper<Outcome> saved = new ReadOnlyObjectWrapper<>(this, "saved");
    private final ReadOnlyObjectWrapper<Outcome> ejected = new ReadOnlyObjectWrapper<>(this, "ejected");
    private final ReadOnlyObjectWrapper<Step> running = new ReadOnlyObjectWrapper<>(this, "running");
    private final ReadOnlyStringWrapper notice = new ReadOnlyStringWrapper(this, "notice", "");
    private final ReadOnlyStringWrapper driveStatus = new ReadOnlyStringWrapper(this, "driveStatus", "");
    private final ReadOnlyStringWrapper summary = new ReadOnlyStringWrapper(this, "summary", "");
    private final ReadOnlyBooleanWrapper busy = new ReadOnlyBooleanWrapper(this, "busy");
    private final ReadOnlyBooleanWrapper stuck = new ReadOnlyBooleanWrapper(this, "stuck");
    private final ReadOnlyBooleanWrapper canSave = new ReadOnlyBooleanWrapper(this, "canSave");
    private final ReadOnlyObjectWrapper<Volume> ejectable = new ReadOnlyObjectWrapper<>(this, "ejectable");

    private final ReadOnlyObjectWrapper<Sent> sent = new ReadOnlyObjectWrapper<>(this, "sent");
    private final ReadOnlyStringWrapper held = new ReadOnlyStringWrapper(this, "held", "");
    private final ReadOnlyDoubleWrapper progress = new ReadOnlyDoubleWrapper(this, "progress", -1);
    private final ReadOnlyBooleanWrapper cancellable = new ReadOnlyBooleanWrapper(this, "cancellable");

    /** Null when the app can't send. */
    private final Wireless wireless;
    /** For as long as the app runs, how the last send of what is or may be on a machine ended. */
    private final Map<OnMachine, Sent> onMachine = new HashMap<>();
    /** The message of the last send that nobody knows the end of, or null, and the file of its design. */
    private Sent unanswered;
    private Path questionFile;
    /** Whether something ended that the person couldn't see, since the dialog was gone. */
    private boolean unseen;
    /** The send that runs, or null. */
    private volatile MachineTransfer transfer;
    private Format checkedFormat = Format.PES;

    /** Chosen or ejectable drives that a list left out while a save or an eject ran. */
    private final List<Volume> missed = new ArrayList<>();
    private Prepared prepared;
    /** The plan of the latest check that was started, or null. */
    private StitchPlan checking;
    private Pending pending;
    /** For files that couldn't be read back, the digest of what was written. */
    private final Map<String, String> unconfirmed = new ConcurrentHashMap<>();
    private boolean abandoned;
    private boolean shown;
    /** Whether the drives were listed at all since the person asked to save. */
    private boolean listed;
    /** Set once the person chose, one drive was chosen for them, or there was more than one to choose from. */
    private boolean chosen;
    /** Read in the background to skip a check that nobody waits for anymore. */
    private volatile long latestCheck;

    /**
     * @param background    runs the checks
     * @param saving        runs the saves and the ejects, and has to let a running one finish when the app closes
     * @param userInterface runs what changes the properties
     */
    public ExportViewModel(DesignViewModel designs, MachineViewModel machines, VolumeService volumes, Disk disk,
                           Executor background, Executor saving, Executor userInterface) {
        this(designs, machines, volumes, disk, background, saving, userInterface, null);
    }

    /** @param wireless what sending to the machine needs, or null to leave that out */
    public ExportViewModel(DesignViewModel designs, MachineViewModel machines, VolumeService volumes, Disk disk,
                           Executor background, Executor saving, Executor userInterface, Wireless wireless) {
        this.wireless = wireless;
        this.designs = designs;
        this.machines = machines;
        this.volumes = volumes;
        this.disk = disk;
        this.background = background;
        this.saving = saving;
        this.userInterface = userInterface;
        designs.planProperty().addListener(_ -> check());
        // A change listener, because an invalidation listener fires only once while nobody reads the property.
        designs.workingProperty().addListener((_, _, _) -> {
            // A plan that stayed the same while another one was worked out is checked again.
            if (!designs.planIsCurrent() || checking != designs.planProperty().get()) {
                check();
            }
        });
        designs.designProperty().addListener(_ -> suggestName());
        designs.baseNameProperty().addListener((_, _, _) -> suggestName());
        designs.designProperty().addListener(_ -> forgetQuestionOfAnotherDesign());
        designs.designProperty().addListener(_ -> letGoOfTheMachine());
        machines.unitProperty().addListener(_ -> check());
        machines.machineProperty().addListener(_ -> check());
        destination.addListener(_ -> {
            if (effectiveFormat() != checkedFormat) {
                check();
            }
        });
        if (wireless != null) {
            wireless.memory().machineProperty().addListener((_, _, _) -> followMemory());
        }
        format.addListener(_ -> check());
        name.addListener(_ -> check());
    }

    /**
     * Begins anew, when the person asks to save. What runs stays as it is, and what ended without being seen is said.
     */
    public void start() {
        shown = true;
        if (busy.get()) {
            check();
            return;
        }
        Sent missedSend = unseen ? sent.get() : null;
        Outcome missedSave = unseen ? saved.get() : null;
        if (unseen && pending != null) {
            missedSave = new Outcome(false, "Nothing was saved, because there is a file with that name. Save again.");
        }
        Outcome missedEject = unseen ? ejected.get() : null;
        Volume stillEjectable = unseen ? ejectable.get() : null;
        unseen = false;
        listed = false;
        chosen = false;
        destination.set(null);
        drives.set(List.of());
        driveStatus.set(LOOKING);
        ejectable.set(null);
        forgetResults();
        format.set(Format.PES);
        suggestName();
        check();
        sent.set(missedSend != null ? missedSend : unanswered);
        saved.set(missedSave);
        ejected.set(missedEject);
        ejectable.set(stillEjectable);
    }

    /** The person is done with saving. A save that runs still finishes. */
    public void stop() {
        shown = false;
        latestCheck++;
        // Changes aren't checked from now on, so what was checked must not leave anymore.
        prepared = null;
        forgetQuestion();
        canSave.set(false);
    }

    /** Takes over the drives that are there now. A drive is chosen by itself only when there never was another. */
    public void showDrives(List<Volume> found) {
        boolean first = !listed;
        listed = true;
        drives.set(List.copyOf(found));
        driveStatus.set(found.isEmpty() ? "No USB drive found. Plug one in, or choose a folder." : "");
        if (busy.get()) {
            if (destination.get() instanceof Destination.Drive(Volume selected)) {
                remember(selected);
            }
            remember(ejectable.get());
        } else {
            reconcile();
        }
        chosen |= found.size() > 1;
        if (first && found.isEmpty()) {
            chooseTheOnlyWay();
        }
        update();
    }

    /**
     * Without a drive the remembered machine is what there is to choose. Only when the first list arrives, so that
     * nothing changes under the person's eyes later, and choosing contacts nothing.
     */
    private void chooseTheOnlyWay() {
        if (shown && !busy.get() && !chosen && destination.get() == null && remembered() != null) {
            chosen = true;
            destination.set(new Destination.Machine(remembered()));
        }
    }

    /** Says that the drives can't be listed, when no list arrived in all this time. */
    public void drivesNotListed() {
        if (!listed) {
            driveStatus.set("The USB drives can't be listed. Choose a folder instead, and pick the drive there.");
        }
    }

    public void select(Destination next) {
        if (busy.get() || next == null || next.equals(destination.get())) {
            return;
        }
        chosen = true;
        destination.set(next);
        forgetQuestion();
        forgetResults();
        update();
    }

    /**
     * Whether the app may close now. Every way out asks here. While a save or an eject runs, the answer is no and the
     * step is shown, and nobody is asked about changes that are being saved.
     *
     * @param showStep brings what runs in front of the person
     */
    public boolean mayLeave(Runnable showStep) {
        if (busy.get()) {
            showStep.run();
            return false;
        }
        return designs.mayDiscard();
    }

    /**
     * Says that the save or the eject that runs has taken {@link #LONGEST_STEP}. A send ends by itself, because every
     * wait for the machine has a limit.
     */
    public void noAnswer() {
        stuck.set(busy.get() && transfer == null);
    }

    /**
     * Gives up on a save or an eject that doesn't end, so that the app can close. Does nothing while there is still
     * reason to wait.
     *
     * @return whether the app has to end now
     */
    public boolean abandon() {
        abandoned |= stuck.get();
        return abandoned;
    }

    /** Whether the app closes without waiting for what runs. */
    public boolean abandoned() {
        return abandoned;
    }

    /** Whether the drive hasn't answered for too long. */
    public ReadOnlyBooleanProperty stuckProperty() {
        return stuck.getReadOnlyProperty();
    }

    /**
     * Saves or sends what was checked. Does nothing while the design has an error or isn't checked, while something
     * runs, and for a design that may already be on the machine.
     */
    public void save() {
        if (!canSave.get()) {
            return;
        }
        switch (destination.get()) {
            case Destination.OnDisk place -> run(new Pending(prepared, place, null), false);
            case Destination.Machine(RememberedMachine machine) -> send(machine);
        }
    }

    /**
     * Lets the person look for the machine, and takes it as the place only when they picked one there and confirmed
     * it. Otherwise the chosen place stays, so that a button that said "Save" never turns into "Send" by itself. Does
     * nothing while a save or a send runs.
     *
     * @param search opens "Find my machine", and says once it is closed whether a machine was picked
     */
    public void lookForMachine(BooleanSupplier search) {
        if (!busy.get() && search.getAsBoolean()) {
            chooseMachine();
        }
    }

    /** Takes the machine that was picked last, after the person looked for one. */
    public void chooseMachine() {
        if (remembered() != null) {
            select(new Destination.Machine(remembered()));
        }
    }

    /**
     * Stops a send while the machine is only asked, when the app is ending without having waited for it. Unlike every
     * other method this one may be called on any thread, and changes no property.
     */
    public void abandonSend() {
        MachineTransfer now = transfer;
        if (now != null) {
            now.cancel();
        }
    }

    /** Stops a send while the machine is only asked. Does nothing once the design is on its way. */
    public void cancel() {
        if (transfer != null && transfer.cancel()) {
            cancellable.set(false);
            running.set(new Step("Stopping…", "Stopping the send."));
        }
    }

    /** The person looked, and wants to be able to send a design again that is or may be on the machine. */
    public void allowSendingAgain() {
        OnMachine key = onMachine();
        if (key != null && !busy.get()) {
            onMachine.remove(key);
            unanswered = null;
            sent.set(null);
            update();
        }
    }

    /** Answers the question whether to replace a file with yes. */
    public void replace() {
        Pending answered = pending;
        if (answered == null) {
            return;
        }
        forgetQuestion();
        if (answered.prepared() == prepared && samePlace(answered.destination(), destination.get())
                && prepared.plan() == designs.planProperty().get()) {
            run(new Pending(prepared, answered.destination(), answered.seen()), true);
        } else {
            saved.set(new Outcome(false, "Nothing was saved, because something changed. Save again."));
            update();
        }
    }

    /** Answers the question whether to replace a file with no. */
    public void keep() {
        if (pending != null) {
            forgetQuestion();
            saved.set(new Outcome(false, "Nothing was saved. The file that was there is unchanged."));
            update();
        }
    }

    /** Ejects the drive that was just saved to. */
    public void eject() {
        Volume volume = ejectable.get();
        if (volume == null || busy.get()) {
            return;
        }
        String drive = new Destination.Drive(volume).title();
        busy.set(true);
        ejected.set(null);
        running.set(new Step("Ejecting…", "Ejecting " + drive + "." + KEEP_IN));
        update();
        saving.execute(() -> {
            EjectResult result = attempt(() -> volumes.eject(volume), () -> new EjectResult.Failed(
                    "The drive couldn't be ejected. Eject it in the Finder or Explorer before you pull it out."));
            userInterface.execute(() -> {
                running.set(null);
                busy.set(false);
                stuck.set(false);
                boolean done = result instanceof EjectResult.Done;
                if (done) {
                    dropEject();
                    if (destination.get() instanceof Destination.Drive(Volume selected)
                            && selected.isSameDrive(volume)) {
                        destination.set(null);
                    }
                }
                ejected.set(new Outcome(done, drive + ": " + result.message()));
                unseen |= !shown;
                // A drive that was just ejected is still in the list, which isn't a reason to say it is missing.
                reconcile();
                update();
            });
        });
    }

    public ReadOnlyObjectProperty<List<Volume>> drivesProperty() {
        return drives.getReadOnlyProperty();
    }

    /** Where to save, or null when nothing is chosen. */
    public ReadOnlyObjectProperty<Destination> destinationProperty() {
        return destination.getReadOnlyProperty();
    }

    public ObjectProperty<Format> formatProperty() {
        return format;
    }

    /** The name as typed. */
    public StringProperty nameProperty() {
        return name;
    }

    /** The name that the file gets, which the machine shows. */
    public ReadOnlyStringProperty fileNameProperty() {
        return fileName.getReadOnlyProperty();
    }

    public ReadOnlyObjectProperty<List<Finding>> findingsProperty() {
        return findings.getReadOnlyProperty();
    }

    /** The unit that lengths are shown in. */
    public LengthUnit unit() {
        return machines.unit();
    }

    /** The plan that was checked, or null while a check runs. A fix may only be offered for it. */
    public StitchPlan checkedPlan() {
        return prepared == null ? null : prepared.plan();
    }

    public ReadOnlyStringProperty checkStatusProperty() {
        return checkStatus.getReadOnlyProperty();
    }

    /** Asks whether to replace a file, or is empty. Answer with {@link #replace()} or {@link #keep()}. */
    public ReadOnlyStringProperty questionProperty() {
        return question.getReadOnlyProperty();
    }

    /** What the last save did, or null. */
    public ReadOnlyObjectProperty<Outcome> savedProperty() {
        return saved.getReadOnlyProperty();
    }

    /** What the last eject did, or null. */
    public ReadOnlyObjectProperty<Outcome> ejectedProperty() {
        return ejected.getReadOnlyProperty();
    }

    /** The save or eject that runs now, or null. */
    public ReadOnlyObjectProperty<Step> runningProperty() {
        return running.getReadOnlyProperty();
    }

    /** Says that the chosen drive is gone, or is empty. */
    public ReadOnlyStringProperty noticeProperty() {
        return notice.getReadOnlyProperty();
    }

    /** Says why no drive is listed, or is empty. */
    public ReadOnlyStringProperty driveStatusProperty() {
        return driveStatus.getReadOnlyProperty();
    }

    /** What is being saved: the design, its size, its thread changes and what was changed. */
    public ReadOnlyStringProperty summaryProperty() {
        return summary.getReadOnlyProperty();
    }

    /** Whether a save or an eject runs. */
    public ReadOnlyBooleanProperty busyProperty() {
        return busy.getReadOnlyProperty();
    }

    /** Whether the app can send to a machine at all. */
    public boolean canSend() {
        return wireless != null;
    }

    /** The machine to offer in the list of places, or null. */
    public RememberedMachine remembered() {
        return wireless == null ? null : wireless.memory().machine();
    }

    /** Tells when {@link #remembered()} changes. Null when the app can't send. */
    public ReadOnlyObjectProperty<RememberedMachine> rememberedProperty() {
        return wireless == null ? null : wireless.memory().machineProperty();
    }

    /** What the last send did, or null. */
    public ReadOnlyObjectProperty<Sent> sentProperty() {
        return sent.getReadOnlyProperty();
    }

    /** Says why the design can't be sent again without asking for it, or is empty. */
    public ReadOnlyStringProperty heldProperty() {
        return held.getReadOnlyProperty();
    }

    /** How far what runs is, from 0 to 1, or -1 when that isn't known. */
    public ReadOnlyDoubleProperty progressProperty() {
        return progress.getReadOnlyProperty();
    }

    /** Whether what runs can still be stopped with {@link #cancel()}. */
    public ReadOnlyBooleanProperty cancellableProperty() {
        return cancellable.getReadOnlyProperty();
    }

    public ReadOnlyBooleanProperty canSaveProperty() {
        return canSave.getReadOnlyProperty();
    }

    /** The drive that was saved to and can be ejected, or null. */
    public ReadOnlyObjectProperty<Volume> ejectableProperty() {
        return ejectable.getReadOnlyProperty();
    }

    private void suggestName() {
        if (designs.design().isPresent()) {
            MachineProfile machine = machines.machine();
            String base = designs.baseName(first -> SafeNames.clean(first, machine, List.of()));
            name.set(SafeNames.clean(base, machine, List.of()));
        }
    }

    private void check() {
        if (!shown) {
            return;
        }
        long request = ++latestCheck;
        checking = null;
        prepared = null;
        forgetQuestion();
        if (!busy.get()) {
            forgetResults();
        }
        findings.set(List.of());
        StitchPlan plan = designs.planProperty().get();
        Format type = effectiveFormat();
        checkedFormat = type;
        MachineProfile machine = machines.machine();
        LengthUnit unit = machines.unit();
        String base = SafeNames.clean(withoutExtension(name.get()), machine, List.of());
        fileName.set(base + "." + type.codec.extensions().iterator().next());
        summary.set(plan == null ? "" : summarize(plan, unit));
        if (plan == null) {
            checkStatus.set("No design is open.");
            update();
            return;
        }
        checkStatus.set("Checking the layout…");
        update();
        // A newer plan is on its way, and it gets checked when it is there.
        if (!designs.planIsCurrent()) {
            return;
        }
        checking = plan;
        List<LayoutFindings.Design> placed = designs.layoutDesigns();
        background.execute(() -> {
            if (request != latestCheck) {
                return;
            }
            Prepared result = attempt(() -> {
                try {
                    return DesignFiles.prepare(plan, type.codec, base, machine, unit);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }, () -> null);
            List<Finding> said = result == null ? List.of()
                    : LayoutFindings.say(result.findings(), plan, placed, machine, unit);
            userInterface.execute(() -> {
                if (request != latestCheck) {
                    return;
                }
                prepared = result;
                if (result == null) {
                    checkStatus.set("Stitchwren ran into a fault while checking the layout, so it can't be saved "
                            + "or sent.");
                } else {
                    List<Finding> all = new ArrayList<>(said);
                    all.addAll(designs.layoutFindings(machine));
                    findings.set(List.copyOf(all));
                    checkStatus.set(status(type, machine, all.isEmpty()));
                }
                update();
            });
        });
    }

    /** The window checks for the kind of file that the machine likes best, so another kind is named here. */
    private static String status(Format type, MachineProfile machine, boolean clean) {
        String preferred = machine.formats().getFirst();
        String other = type.codec.extensions().contains(preferred) ? "" : "Checked as a "
                + type.name() + " file. The main window checks a " + preferred.toUpperCase(Locale.ROOT)
                + " file, so it can list other things.";
        String none = clean ? "No problems found for the " + machine.name() + "." : "";
        return String.join(" ", other, none).strip();
    }

    private void run(Pending work, boolean replace) {
        busy.set(true);
        forgetResults();
        String into = work.destination() instanceof Destination.Drive
                ? KEEP_IN : " If that is on a drive, don't pull it out yet.";
        running.set(new Step("Saving…",
                "Saving " + work.prepared().fileName() + " to " + work.destination().title() + "." + into));
        // A drive that was saved to earlier isn't offered once the save goes somewhere else.
        if (ejectable.get() != null && !samePlace(new Destination.Drive(ejectable.get()), work.destination())) {
            ejectable.set(null);
        }
        update();
        Path opened = designs.openedFile().orElse(null);
        List<Path> added = designs.addedFiles();
        designs.writingForMachine(work.prepared().plan());
        saving.execute(() -> {
            if (opened != null) {
                designs.learn(opened);
            }
            added.forEach(designs::learn);
            Runnable finish = attempt(() -> saveNow(work, replace, opened, added),
                    () -> () -> saved.set(new Outcome(false,
                    "Stitchwren ran into a fault while saving. Don't count on " + work.prepared().fileName()
                            + " being there. Look before you use the drive.")));
            userInterface.execute(() -> {
                running.set(null);
                busy.set(false);
                stuck.set(false);
                designs.writingForMachine(null);
                finish.run();
                unseen |= !shown;
                reconcile();
                update();
            });
        });
    }

    /** Runs where saving runs, and returns what to show. */
    private Runnable saveNow(Pending work, boolean replace, Path opened, List<Path> added) {
        String file = work.prepared().fileName();
        Destination.OnDisk place = work.destination();
        if (place instanceof Destination.Drive(Volume volume)) {
            // Another drive can turn up at the same path, so the list is asked again.
            try {
                if (same(volumes.drives(), volume).isEmpty()) {
                    return failed("Nothing was saved. " + place.title() + " isn't there anymore.");
                }
            } catch (IOException e) {
                LOG.log(System.Logger.Level.WARNING, "Couldn't list the drives", e);
                return failed("Nothing was saved, because Stitchwren couldn't check that the drive is still the same "
                        + "one. Try again, or use \"A folder\" and choose the drive there.");
            }
        }
        String key = place.path().resolve(file).toString().toLowerCase(Locale.ROOT);
        SaveResult result = work.prepared().save(disk, place.path(), replace, work.seen(), unconfirmed.get(key));
        if (result instanceof SaveResult.Unconfirmed) {
            unconfirmed.put(key, ProjectFiles.digest(work.prepared().checkedBytes()));
        } else if (result instanceof SaveResult.Saved) {
            unconfirmed.remove(key);
        }
        return switch (result) {
            case SaveResult.Failed(String message) -> failed(message);
            case SaveResult.Unconfirmed(Path written, String message) -> {
                designs.learn(written);
                yield () -> {
                    designs.wrote(written);
                    designs.forgetSaved(written);
                    saved.set(new Outcome(false, message));
                };
            }
            case SaveResult.Changed _ -> throw new IllegalStateException("A design save asks instead");
            case SaveResult.Exists(Path there) -> {
                String asked;
                if (isOpened(there, opened)) {
                    asked = there.getFileName() + " is the file you opened. Saving over it replaces your original. "
                            + "Replace it?";
                } else if (added.stream().anyMatch(original -> isOpened(there, original))) {
                    asked = there.getFileName() + " is a file that you added. Saving over it replaces your original. "
                            + "Replace it?";
                } else {
                    asked = "There is already a file called " + there.getFileName() + " in " + place.title()
                            + ". Replace it?";
                }
                Pending next = new Pending(work.prepared(), work.destination(), digest(there));
                yield () -> {
                    if (work.prepared() != prepared) {
                        saved.set(new Outcome(false,
                                "Nothing was saved, because the layout changed in the meantime. Save again."));
                        return;
                    }
                    pending = next;
                    question.set(asked);
                };
            }
            case SaveResult.Saved(Path written, List<String> notes) -> {
                StringBuilder message = new StringBuilder("Saved ").append(written.getFileName())
                        .append(" to ").append(place.title()).append(". It was read back from there and matches.");
                notes.forEach(note -> message.append(' ').append(note));
                if (!written.getFileName().toString().equals(file)) {
                    message.append(" It kept the capital letters of the file it replaced.");
                }
                Volume drive = place instanceof Destination.Drive(Volume volume) ? volume : null;
                Path replaced = isOpened(written, opened) ? opened : null;
                designs.learn(written);
                yield () -> {
                    if (keepsNoArrangement()) {
                        message.append(' ').append(ONLY_A_PROJECT);
                    }
                    designs.wrote(written);
                    designs.saved(work.prepared().plan(), !file.toLowerCase(Locale.ROOT).endsWith(".dst"), replaced,
                            written);
                    ejectable.set(drive);
                    saved.set(new Outcome(true, message + (drive == null ? "" : ADVICE)));
                };
            }
        };
    }

    /** The digest of the file that the person is asked about, or null when it can't be read. */
    private String digest(Path file) {
        try {
            return ProjectFiles.digest(disk.read(file, (int) DesignFiles.MAX_FILE_SIZE + 1));
        } catch (IOException e) {
            LOG.log(System.Logger.Level.DEBUG, "Couldn't read " + file, e);
            return null;
        }
    }

    /** Whether the layout has several designs that no project file keeps. */
    private boolean keepsNoArrangement() {
        return designs.projectProperty().get() == null && designs.documentProperty().get().objects().size() > 1;
    }

    private Runnable failed(String message) {
        return () -> saved.set(new Outcome(false, message));
    }

    private static boolean isOpened(Path there, Path opened) {
        if (opened == null) {
            return false;
        }
        try {
            return Files.exists(opened) && Files.isSameFile(there, opened);
        } catch (IOException e) {
            LOG.log(System.Logger.Level.WARNING, "Couldn't compare " + there + " with " + opened, e);
            return false;
        }
    }

    /** A fault must not leave the window waiting forever. */
    private static <T> T attempt(Supplier<T> work, Supplier<T> otherwise) {
        try {
            return work.get();
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.ERROR, "Saving or ejecting failed", e);
            return otherwise.get();
        }
    }

    private Format effectiveFormat() {
        return destination.get() instanceof Destination.Machine ? Format.PES : format.get();
    }

    private void send(RememberedMachine machine) {
        AtomicReference<MachineTransfer.Progress> latest = new AtomicReference<>();
        MachineTransfer next = new MachineTransfer(machine, prepared, step -> {
            // Progress comes many times a second, so only the newest one waits for the user interface.
            if (latest.getAndSet(step) == null) {
                userInterface.execute(() -> showProgress(latest.getAndSet(null)));
            }
        });
        transfer = next;
        Path file = designs.design().map(OpenDesign::file).orElse(null);
        busy.set(true);
        forgetResults();
        unanswered = null;
        sent.set(null);
        ejectable.set(null);
        progress.set(-1);
        cancellable.set(true);
        running.set(new Step("Asking the machine…", "Asking " + MachineText.name(machine) + " who it is and how much "
                + "room it has. Nothing of the design has been sent yet, and you can still stop."));
        update();
        wireless.sending().execute(() -> {
            MachineTransfer.End end = next.run(wireless.sender());
            userInterface.execute(() -> finishSend(next, end, file));
        });
    }

    private void showProgress(MachineTransfer.Progress now) {
        if (transfer == null || now == null) {
            return;
        }
        cancellable.set(false);
        String file = transfer.design().fileName();
        String to = MachineText.name(transfer.machine());
        String noStop = " This can't be stopped now, because nobody would know whether it arrived.";
        Step step = now.stage() == MachineTransfer.Stage.WAITING
                ? new Step("Waiting for the machine…", "Waiting for " + to + " to answer that it took " + file
                        + ". This can last up to two minutes." + noStop)
                : new Step("Sending…", "Sending " + file + " to " + to + "." + noStop);
        // The same words aren't set again, so that they aren't read out again and again.
        if (!step.equals(running.get())) {
            running.set(step);
        }
        progress.set(now.share());
    }

    private void finishSend(MachineTransfer done, MachineTransfer.End end, Path source) {
        transfer = null;
        running.set(null);
        busy.set(false);
        stuck.set(false);
        cancellable.set(false);
        progress.set(-1);
        RememberedMachine machine = done.machine();
        String file = done.design().fileName();
        followMemory();
        // Another design may be open by now, and then its changes are none of this message.
        boolean unsaved = designs.planProperty().get() == done.design().plan() && designs.unsavedChanges().isPresent();
        boolean arranged = unsaved && keepsNoArrangement();
        Sent result = switch (end.kind()) {
            case ACCEPTED -> new Sent(Sent.Kind.ACCEPTED, arranged
                    ? MachineText.accepted(file, end.storedAs(), false, false) + " " + ONLY_A_PROJECT
                    : MachineText.accepted(file, end.storedAs(), unsaved, designs.projectProperty().get() != null),
                    false);
            case NOT_SENT -> new Sent(Sent.Kind.NOT_SENT, MachineText.notSent(file,
                    FailureText.ofSend(end.failure().failure(), machines.unit())), end.searchAgain());
            case STOPPED -> new Sent(Sent.Kind.NOT_SENT, MachineText.stopped(file), false);
            case UNCERTAIN -> new Sent(Sent.Kind.UNCERTAIN, MachineText.uncertain(file, machine, end.refused()),
                    end.searchAgain());
        };
        if (result.kind() != Sent.Kind.NOT_SENT) {
            onMachine.put(OnMachine.of(done.design().plan(), machine), result);
        }
        if (result.kind() == Sent.Kind.UNCERTAIN) {
            unanswered = result;
            questionFile = source;
        }
        sent.set(result);
        unseen |= !shown;
        reconcile();
        update();
    }

    /** Brings the chosen machine in line with the remembered one. A send that runs keeps the one it began with. */
    private void followMemory() {
        if (busy.get() || !(destination.get() instanceof Destination.Machine(RememberedMachine before))) {
            return;
        }
        RememberedMachine now = remembered();
        if (!before.equals(now)) {
            forgetResults();
            destination.set(now == null ? null : new Destination.Machine(now));
            update();
        }
    }

    /**
     * A design that is opened while the window is up, as the menu of a Mac allows, is not one that the person chose to
     * send. The machine has to be chosen for it, or a key that is still held could send it.
     */
    private void letGoOfTheMachine() {
        if (shown && destination.get() instanceof Destination.Machine) {
            destination.set(null);
            update();
        }
    }

    /** Opening another design ends what was said about one that may or may not have arrived. */
    private void forgetQuestionOfAnotherDesign() {
        Path open = designs.design().map(OpenDesign::file).orElse(null);
        if (unanswered != null && !busy.get() && !Objects.equals(open, questionFile)) {
            if (sent.get() == unanswered) {
                sent.set(null);
            }
            unanswered = null;
        }
    }

    /** What would be on the machine after sending now, or null when the machine isn't chosen. */
    private OnMachine onMachine() {
        StitchPlan plan = designs.planProperty().get();
        return plan != null && destination.get() instanceof Destination.Machine(RememberedMachine machine)
                ? OnMachine.of(plan, machine)
                : null;
    }

    private void remember(Volume volume) {
        if (volume != null && same(drives.get(), volume).isEmpty()) {
            missed.add(volume);
        }
    }

    /**
     * A drive that was away while a step ran may not be the same one anymore, or hold what it held, so it is neither
     * chosen nor offered to eject until the person chooses it again.
     */
    private void dropMissed() {
        for (Volume gone : missed) {
            boolean offered = ejectable.get() != null && ejectable.get().isSameDrive(gone);
            boolean selected = destination.get() instanceof Destination.Drive(Volume at) && at.isSameDrive(gone);
            if (offered) {
                dropEject();
            }
            if (selected) {
                destination.set(null);
                forgetQuestion();
            }
            if (offered || selected) {
                String title = new Destination.Drive(gone).title();
                notice.set(same(drives.get(), gone).isPresent()
                        ? title + " went away while Stitchwren was working, so it isn't chosen anymore. "
                                + "Choose it again if you want to use it."
                        : title + " isn't there anymore.");
            }
        }
        missed.clear();
    }

    /** Brings the chosen drive and the drive to eject in line with the drives that are there. */
    private void reconcile() {
        dropMissed();
        if (ejectable.get() != null) {
            Optional<Volume> now = same(drives.get(), ejectable.get());
            if (now.isPresent()) {
                ejectable.set(now.get());
            } else if (listed) {
                dropEject();
            }
        }
        if (listed && destination.get() instanceof Destination.Drive(Volume selected)) {
            Optional<Volume> now = same(drives.get(), selected);
            if (now.isPresent()) {
                destination.set(new Destination.Drive(now.get()));
            } else {
                destination.set(null);
                forgetQuestion();
                notice.set("The drive you chose isn't there anymore.");
            }
        } else if (destination.get() == null && !chosen && drives.get().size() == 1 && ejected.get() == null) {
            destination.set(new Destination.Drive(drives.get().getFirst()));
            chosen = true;
        }
    }

    /** Takes the offer to eject away, and with it the advice to do so. */
    private void dropEject() {
        ejectable.set(null);
        Outcome last = saved.get();
        if (last != null && last.success()) {
            saved.set(new Outcome(true, last.message().replace(ADVICE, "")));
        }
    }

    private void forgetResults() {
        saved.set(null);
        // Not knowing whether a design arrived stays said, with what to do, while the person goes on.
        if (sent.get() != unanswered) {
            sent.set(null);
        }
        ejected.set(null);
        notice.set("");
    }

    private String summarize(StitchPlan plan, LengthUnit unit) {
        String name = designs.name();
        String size = HoopFit.written(plan)
                .map(bounds -> unit.format(bounds.width(), bounds.height()))
                .orElse("nothing");
        List<String> fixes = designs.fixedProperty().get();
        return String.join("\n", name,
                "Size: " + size,
                "Thread changes: " + plan.threadChanges(),
                designs.recoloredProperty().get() ? "Threads: changed by you"
                        : designs.documentProperty().get().objects().size() > 1 ? "Threads: as in the files"
                                : "Threads: as in the file",
                fixes.isEmpty() ? "Fixes: none" : "Fixes: " + String.join(", ", fixes));
    }

    private void forgetQuestion() {
        pending = null;
        question.set("");
    }

    private void update() {
        OnMachine key = busy.get() ? null : onMachine();
        Sent before = key == null ? null : onMachine.get(key);
        held.set(before == null ? "" : MachineText.held(before.kind() == Sent.Kind.ACCEPTED));
        canSave.set(prepared != null && prepared.canBeSaved() && prepared.plan() == designs.planProperty().get()
                && designs.planIsCurrent() && destination.get() != null && !busy.get() && pending == null && before == null);
    }

    /** Whether both are the same place. The free space of a drive may have changed. */
    private static boolean samePlace(Destination one, Destination other) {
        return one instanceof Destination.Drive(Volume volume) && other instanceof Destination.Drive(Volume now)
                ? volume.isSameDrive(now)
                : one.equals(other);
    }

    private static Optional<Volume> same(List<Volume> found, Volume volume) {
        return found.stream().filter(volume::isSameDrive).findFirst();
    }

    private static String withoutExtension(String typed) {
        return typed.strip().replaceFirst("(?i)\\.(pes|dst)$", "");
    }
}
