// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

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
import io.github.cbartram.stitchwren.files.SaveResult;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/**
 * Saving the open design to a drive or a folder. The design is checked and encoded whenever something about it changes,
 * and only those bytes can be saved. Every method is called on the user interface thread, and every property changes
 * on it.
 */
public final class ExportViewModel {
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

    /** Where to save. */
    public sealed interface Destination {
        Path path();

        /** How messages call the place. */
        String title();

        record Drive(Volume volume) implements Destination {
            @Override
            public Path path() {
                return volume.path();
            }

            @Override
            public String title() {
                return volume.name().isBlank() ? "the drive at " + volume.path() : volume.name();
            }
        }

        record Folder(Path path) implements Destination {
            @Override
            public String title() {
                return path.toString();
            }
        }
    }

    /** What the last save, or the last eject, did. */
    public record Outcome(boolean success, String message) {
    }

    /** A save or an eject that runs now. */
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

    private record Pending(Prepared prepared, Destination destination) {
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

    /** Chosen or ejectable drives that a list left out while a save or an eject ran. */
    private final List<Volume> missed = new ArrayList<>();
    private Prepared prepared;
    private Pending pending;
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
        this.designs = designs;
        this.machines = machines;
        this.volumes = volumes;
        this.disk = disk;
        this.background = background;
        this.saving = saving;
        this.userInterface = userInterface;
        designs.planProperty().addListener(_ -> check());
        designs.designProperty().addListener(_ -> suggestName());
        machines.unitProperty().addListener(_ -> check());
        format.addListener(_ -> check());
        name.addListener(_ -> check());
    }

    /** Begins anew, when the person asks to save. */
    public void start() {
        shown = true;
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
    }

    /** The person is done with saving. A save that runs still finishes. */
    public void stop() {
        shown = false;
        latestCheck++;
    }

    /** Takes over the drives that are there now. A drive is chosen by itself only when there never was another. */
    public void showDrives(List<Volume> found) {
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
        update();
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

    /** Says that the save or the eject that runs has taken {@link #LONGEST_STEP}. */
    public void noAnswer() {
        stuck.set(busy.get());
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

    /** Saves what was checked. Does nothing while the design has an error or isn't checked. */
    public void save() {
        if (!canSave.get()) {
            return;
        }
        run(new Pending(prepared, destination.get()), false);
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
            run(new Pending(prepared, destination.get()), true);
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

    public ReadOnlyBooleanProperty canSaveProperty() {
        return canSave.getReadOnlyProperty();
    }

    /** The drive that was saved to and can be ejected, or null. */
    public ReadOnlyObjectProperty<Volume> ejectableProperty() {
        return ejectable.getReadOnlyProperty();
    }

    private void suggestName() {
        designs.design().ifPresent(design -> name.set(
                SafeNames.clean(DesignFiles.baseName(design.file()), machines.machine(), List.of())));
    }

    private void check() {
        if (!shown) {
            return;
        }
        long request = ++latestCheck;
        prepared = null;
        forgetQuestion();
        if (!busy.get()) {
            forgetResults();
        }
        findings.set(List.of());
        StitchPlan plan = designs.planProperty().get();
        Format type = format.get();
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
        checkStatus.set("Checking the design…");
        update();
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
            userInterface.execute(() -> {
                if (request != latestCheck) {
                    return;
                }
                prepared = result;
                if (result == null) {
                    checkStatus.set("Stitchwren ran into a fault while checking the design, so it can't be saved.");
                } else {
                    List<Finding> all = new ArrayList<>(result.findings());
                    designs.design().ifPresent(design -> all.addAll(design.warningFindings()));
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
        Path opened = designs.design().map(OpenDesign::file).orElse(null);
        saving.execute(() -> {
            Runnable finish = attempt(() -> saveNow(work, replace, opened), () -> () -> saved.set(new Outcome(false,
                    "Stitchwren ran into a fault while saving. Don't count on " + work.prepared().fileName()
                            + " being there. Look before you use the drive.")));
            userInterface.execute(() -> {
                running.set(null);
                busy.set(false);
                stuck.set(false);
                finish.run();
                reconcile();
                update();
            });
        });
    }

    /** Runs where saving runs, and returns what to show. */
    private Runnable saveNow(Pending work, boolean replace, Path opened) {
        String file = work.prepared().fileName();
        Destination place = work.destination();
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
        return switch (work.prepared().save(disk, place.path(), replace)) {
            case SaveResult.Failed(String message) -> failed(message);
            case SaveResult.Exists(Path there) -> {
                String asked = isOpened(there, opened)
                        ? there.getFileName() + " is the file you opened. Saving over it replaces your original. "
                                + "Replace it?"
                        : "There is already a file called " + there.getFileName() + " in " + place.title()
                                + ". Replace it?";
                yield () -> {
                    if (work.prepared() != prepared) {
                        saved.set(new Outcome(false,
                                "Nothing was saved, because the design changed in the meantime. Save again."));
                        return;
                    }
                    pending = work;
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
                yield () -> {
                    designs.saved(work.prepared().plan(), !file.toLowerCase(Locale.ROOT).endsWith(".dst"), replaced);
                    ejectable.set(drive);
                    saved.set(new Outcome(true, message + (drive == null ? "" : ADVICE)));
                };
            }
        };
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
        ejected.set(null);
        notice.set("");
    }

    private String summarize(StitchPlan plan, LengthUnit unit) {
        String name = designs.design().map(OpenDesign::name).orElse("");
        String size = plan.bounds().map(bounds -> unit.format(bounds.width(), bounds.height())).orElse("nothing");
        List<String> fixes = designs.fixedProperty().get();
        return String.join("\n", name,
                "Size: " + size,
                "Thread changes: " + plan.threadChanges(),
                designs.recoloredProperty().get() ? "Threads: changed by you" : "Threads: as in the file",
                fixes.isEmpty() ? "Fixes: none" : "Fixes: " + String.join(", ", fixes));
    }

    private void forgetQuestion() {
        pending = null;
        question.set("");
    }

    private void update() {
        canSave.set(prepared != null && prepared.canBeSaved() && prepared.plan() == designs.planProperty().get()
                && destination.get() != null && !busy.get() && pending == null);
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
