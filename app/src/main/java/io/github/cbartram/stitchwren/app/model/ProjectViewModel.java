// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.app.library.ProjectPreview;
import io.github.cbartram.stitchwren.app.model.DesignViewModel.ProjectOnDisk;
import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.app.usb.VolumeService;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.files.Disk;
import io.github.cbartram.stitchwren.files.ProjectFiles;
import io.github.cbartram.stitchwren.files.SaveResult;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

/**
 * Saving the open design as a project, and the projects that were used last. Every method is called on the user
 * interface thread.
 */
public final class ProjectViewModel {
    /** How many projects the list of the last ones holds. */
    public static final int MOST_RECENT = 10;

    private static final String SETTINGS = "projects";
    private static final int LONGEST_NAME = 40;
    private static final int LONGEST_FOLDER = 60;
    private static final String MACHINE_NOTE =
            " The machine can't read a project. To sew the design, use Save or send\u2026 in the File menu.";

    private final DesignViewModel designs;
    private final SettingsStore store;
    private final Disk disk;
    private final VolumeService volumes;
    private final Executor background;
    private final Executor userInterface;
    private final ReadOnlyBooleanWrapper busy = new ReadOnlyBooleanWrapper(this, "busy");
    private final ReadOnlyObjectWrapper<List<Path>> recent = new ReadOnlyObjectWrapper<>(this, "recent", List.of());
    private final ReadOnlyObjectWrapper<Notice> notice = new ReadOnlyObjectWrapper<>(this, "notice");

    /** For projects that were written and couldn't be read back, the digest of what was written. */
    private final Map<Path, String> unconfirmed = new ConcurrentHashMap<>();
    /** For files that a save stopped at, the digest that was there when the question came, or "" for no file. */
    private final Map<Path, String> asked = new ConcurrentHashMap<>();
    /** The folder of the open or last project when it was there at the latest look, or null. */
    private Path folderThere;
    /** The name for a copy that was worked out when the latest save stopped at a file, or null. */
    private String copy;

    /** What the person said may be done. Without it, the save stops and says what it found. */
    public enum Consent {
        /** The project file may be replaced or written again, although it isn't as it was opened or saved. */
        REPLACE_CHANGED,
        /** A file whose version can't be told may be replaced. */
        REPLACE_UNREADABLE,
        /** A project may be put on a USB drive. */
        ON_DRIVE
    }

    /** How a save ended. Only {@link Saved} wrote anything. */
    public sealed interface Outcome {
        record Saved(Path file, List<String> notes) implements Outcome {
        }

        /** The project file isn't the one that was opened or last saved anymore. */
        record ChangedSince(Path file) implements Outcome {
        }

        /** The file changed while the question whether to replace it was open. */
        record ChangedMeanwhile(Path file) implements Outcome {
        }

        /** The project file was moved or deleted. */
        record Missing(Path file) implements Outcome {
        }

        /** There is a file whose version can't be told. */
        record Unreadable(Path file) implements Outcome {
        }

        /** The place is on a USB drive, where a person may look for a file that the machine can read. */
        record OnDrive(Path file) implements Outcome {
        }

        /** @param message what happened, in plain words */
        record Failed(String message) implements Outcome {
        }
    }

    /**
     * What to say about a save, for a short while.
     *
     * @param saving whether it is still being written
     * @param first  whether this is the first save to this file, so that the notice has more to say
     */
    public record Notice(String text, boolean saving, boolean first) {
    }

    /**
     * @param volumes       tells which places are on a USB drive
     * @param background    runs the saves, one after the other
     * @param userInterface runs what changes the properties
     */
    public ProjectViewModel(DesignViewModel designs, SettingsStore store, Disk disk, VolumeService volumes,
                            Executor background, Executor userInterface) {
        this.designs = designs;
        this.store = store;
        this.disk = disk;
        this.volumes = volumes;
        this.background = background;
        this.userInterface = userInterface;
        recent.set(load());
        designs.projectProperty().addListener(_ -> {
            ProjectOnDisk project = designs.projectProperty().get();
            if (project != null) {
                remember(project.file().toAbsolutePath());
            }
        });
        lookForFolder();
    }

    /** True while a project is saved. */
    public ReadOnlyBooleanProperty busyProperty() {
        return busy.getReadOnlyProperty();
    }

    /** The projects that were opened or saved last, the latest first. */
    public ReadOnlyObjectProperty<List<Path>> recentProperty() {
        return recent.getReadOnlyProperty();
    }

    /** What to say about the latest save, or null. */
    public ReadOnlyObjectProperty<Notice> noticeProperty() {
        return notice.getReadOnlyProperty();
    }

    /** The project file of the open design. */
    public Optional<Path> file() {
        return Optional.ofNullable(designs.projectProperty().get()).map(ProjectOnDisk::file);
    }

    /** The name to suggest for a project of the open design. */
    public String suggestedName() {
        return file().map(DesignFiles::baseName)
                .orElseGet(() -> designs.design().isPresent() ? designs.baseName() : "design")
                + "." + ProjectFiles.EXTENSION;
    }

    /**
     * The folder of the open project, or else of the project that was used last, if it was there at the latest look.
     * The drive is looked at in the background, so that a slow one doesn't stop the window.
     */
    public Optional<Path> lastFolder() {
        lookForFolder();
        return Optional.ofNullable(folderThere);
    }

    private void lookForFolder() {
        Path folder = file().or(() -> recent.get().stream().findFirst())
                .map(file -> file.toAbsolutePath().getParent())
                .orElse(null);
        if (folder == null) {
            folderThere = null;
            return;
        }
        background.execute(() -> {
            Path there = Files.isDirectory(folder) ? folder : null;
            userInterface.execute(() -> folderThere = there);
        });
    }

    /** The name to suggest for a copy of a project that a save just stopped at. It doesn't look at the drive. */
    public String suggestedCopyName(Path project) {
        return copy != null ? copy : DesignFiles.baseName(project) + " copy." + ProjectFiles.EXTENSION;
    }

    /** A name for a copy beside a project, that no file in its folder has. */
    public static String copyName(Path project) {
        String base = DesignFiles.baseName(project) + " copy";
        String name = base + "." + ProjectFiles.EXTENSION;
        for (int number = 2; Files.exists(project.resolveSibling(name)); number++) {
            name = base + " " + number + "." + ProjectFiles.EXTENSION;
        }
        return name;
    }

    /** Why a save didn't happen, in a sentence or two. */
    public static String whyNot(Outcome outcome) {
        return switch (outcome) {
            case Outcome.Saved(Path file, _) -> file.getFileName() + " was saved.";
            case Outcome.ChangedSince(Path file) -> file.getFileName()
                    + " isn't as you opened or last saved it, so nothing was saved.";
            case Outcome.ChangedMeanwhile(Path file) -> file.getFileName()
                    + " changed while the question was open, so nothing was saved.";
            case Outcome.Missing(Path file) -> file.getFileName()
                    + " was moved or deleted, so nothing was saved.";
            case Outcome.Unreadable(Path file) -> file.getFileName()
                    + " is there and can't be read, so nothing was saved.";
            case Outcome.OnDrive(Path file) -> file.getFileName() + " would be on a USB drive, so nothing was saved.";
            case Outcome.Failed(String message) -> message;
        };
    }

    /** The file with the ending of a project, added when it hasn't got it. */
    public static Path withExtension(Path file) {
        String name = String.valueOf(file.getFileName());
        return ProjectFiles.isProject(name) ? file : file.resolveSibling(name + "." + ProjectFiles.EXTENSION);
    }

    /**
     * Saves what is open now as a project, in the background. What is changed while it saves counts as not saved.
     *
     * @param file    where to, ending as a project does
     * @param consent what the person already agreed to
     * @return false when nothing was started, because there is no design or a save runs already
     */
    public boolean save(Path file, Set<Consent> consent, Consumer<Outcome> done) {
        OpenDesign open = designs.design().orElse(null);
        if (open == null || busy.get()) {
            return false;
        }
        Document document = designs.documentProperty().get();
        ProjectOnDisk opened = designs.projectProperty().get();
        Path target = file.toAbsolutePath();
        Set<Consent> agreed = consent.isEmpty() ? EnumSet.noneOf(Consent.class) : EnumSet.copyOf(consent);
        Path openedFile = designs.openedFile().orElse(null);
        busy.set(true);
        copy = null;
        designs.writing(document);
        notice.set(new Notice("Saving " + name(target) + "\u2026", true, false));
        background.execute(() -> {
            boolean own = opened != null && samePlace(target, opened.file().toAbsolutePath());
            Written written = write(document, target, own ? opened : null, agreed);
            remember(target, written.outcome());
            boolean lost = !(written.outcome() instanceof Outcome.Saved) && own && !stillHolds(opened);
            boolean stopped = written.outcome() instanceof Outcome.ChangedSince
                    || written.outcome() instanceof Outcome.ChangedMeanwhile
                    || written.outcome() instanceof Outcome.Unreadable;
            String beside = stopped ? copyName(target) : null;
            if (written.outcome() instanceof Outcome.Saved(Path saved, _)) {
                designs.learn(saved);
            }
            if (openedFile != null) {
                designs.learn(openedFile);
            }
            userInterface.execute(() -> {
                busy.set(false);
                copy = beside;
                designs.writing(null);
                if (written.uncertain()) {
                    designs.projectOverwritten(target);
                }
                // What the project file held isn't known to be there anymore.
                if (lost && designs.design().orElse(null) == open) {
                    designs.markSaved(null);
                }
                if (written.outcome() instanceof Outcome.Saved(Path saved, _)) {
                    notice.set(saved(saved, !own));
                    // Another design may have been opened meanwhile, which this file has nothing to do with.
                    if (designs.design().orElse(null) == open) {
                        designs.markSaved(document);
                        designs.savedAsProject(new ProjectOnDisk(saved, written.digest()));
                        designs.wrote(saved);
                    } else {
                        designs.projectOverwritten(saved);
                        remember(saved);
                    }
                } else {
                    notice.set(null);
                }
                done.accept(written.outcome());
            });
        });
        return true;
    }

    private static String name(Path file) {
        return ShortText.middle(String.valueOf(file.getFileName()), LONGEST_NAME);
    }

    private static Notice saved(Path file, boolean first) {
        Path folder = file.toAbsolutePath().getParent();
        String text = "Saved " + name(file) + " in " + ShortText.middle(String.valueOf(folder), LONGEST_FOLDER) + ".";
        return new Notice(first ? text + MACHINE_NOTE : text, false, first);
    }

    /** @param uncertain whether the file was written and couldn't be read back */
    private record Written(Outcome outcome, String digest, boolean uncertain) {
        static Written not(Outcome outcome) {
            return new Written(outcome, "", false);
        }

        static Written failed(String message) {
            return not(new Outcome.Failed(message));
        }
    }

    /** @param own the project file of the design when the target is that file, and else null */
    private Written write(Document document, Path target, ProjectOnDisk own, Set<Consent> consent) {
        String name = String.valueOf(target.getFileName());
        String unreachable = "Nothing was saved. " + name
                + " couldn't be read or written. Another program may be using it, or the drive is gone.";
        try {
            Set<String> expected = new HashSet<>();
            // A yes to a question counts for the file as it was when the question came.
            String answered = consent.contains(Consent.REPLACE_CHANGED) || consent.contains(Consent.REPLACE_UNREADABLE)
                    ? asked.get(target) : null;
            if (answered != null) {
                // What was asked about, or the project as the app itself knows it, which needs no question.
                Set<String> agreed = new HashSet<>();
                if (!answered.isEmpty()) {
                    agreed.add(answered);
                }
                if (own != null) {
                    agreed.add(own.digest());
                    Optional.ofNullable(unconfirmed.get(target)).ifPresent(agreed::add);
                }
                if (Files.exists(target)) {
                    // Read as bytes, so that a file that is no project still gets the answer that it was asked for.
                    if (!agreed.contains(ProjectFiles.digest(disk.read(target, (int) DesignFiles.MAX_FILE_SIZE + 1)))) {
                        return Written.not(new Outcome.ChangedMeanwhile(target));
                    }
                    expected.addAll(agreed);
                } else if (!answered.isEmpty()) {
                    return Written.not(new Outcome.Missing(target));
                }
            } else if (own != null && !consent.contains(Consent.REPLACE_CHANGED)) {
                expected.add(own.digest());
                Optional.ofNullable(unconfirmed.get(target)).ifPresent(expected::add);
                if (!Files.exists(target)) {
                    return Written.not(new Outcome.Missing(target));
                }
                if (!expected.contains(ProjectFiles.digest(ProjectFiles.load(target)))) {
                    return Written.not(new Outcome.ChangedSince(target));
                }
            }
            if (own == null && !consent.contains(Consent.ON_DRIVE) && onDrive(target)) {
                return Written.not(new Outcome.OnDrive(target));
            }
            byte[] content = ProjectFiles.encode(document,
                    ProjectPreview.png(PlanChain.run(document).plan()));
            return switch (ProjectFiles.save(disk, target, content, consent.contains(Consent.REPLACE_UNREADABLE),
                    expected, unconfirmed.get(target))) {
                case SaveResult.Saved(Path file, List<String> notes) -> {
                    unconfirmed.remove(target);
                    yield new Written(new Outcome.Saved(file, notes), ProjectFiles.digest(content), false);
                }
                case SaveResult.Unconfirmed(_, String message) -> {
                    unconfirmed.put(target, ProjectFiles.digest(content));
                    yield new Written(new Outcome.Failed(message), "", true);
                }
                case SaveResult.Changed _ -> stoppedByAChange(target, answered != null, !expected.isEmpty());
                case SaveResult.Failed(String message) -> Written.failed(message);
                case SaveResult.Exists(Path file) -> Written.not(new Outcome.Unreadable(file));
            };
        } catch (DesignFormatException e) {
            // The file that was opened holds something else now, which can't even be read as a project.
            return Written.not(new Outcome.ChangedSince(target));
        } catch (FileSystemException e) {
            return Written.failed(unreachable);
        } catch (IOException e) {
            // From making the project, in plain words.
            return Written.failed("Nothing was saved. " + e.getMessage());
        } catch (RuntimeException | OutOfMemoryError e) {
            System.getLogger(ProjectViewModel.class.getName())
                    .log(System.Logger.Level.ERROR, "Saving a project failed", e);
            return Written.failed("Nothing was saved. Stitchwren ran into a fault.");
        }
    }

    /** The outcome when the file changed between the first look of a save and its end. */
    private static Written stoppedByAChange(Path target, boolean asked, boolean expected) {
        if (!asked && !expected) {
            return Written.failed("Nothing was saved. " + target.getFileName()
                    + " changed while it was being saved. Save again.");
        }
        if (!Files.exists(target)) {
            return Written.not(new Outcome.Missing(target));
        }
        return Written.not(asked ? new Outcome.ChangedMeanwhile(target) : new Outcome.ChangedSince(target));
    }

    /** Takes note of what is at a file that the person is about to be asked about. */
    private void remember(Path target, Outcome outcome) {
        if (outcome instanceof Outcome.Saved) {
            asked.remove(target);
        } else if (outcome instanceof Outcome.ChangedSince || outcome instanceof Outcome.ChangedMeanwhile
                || outcome instanceof Outcome.Unreadable
                || outcome instanceof Outcome.Missing) {
            try {
                asked.put(target, Files.exists(target)
                        ? ProjectFiles.digest(disk.read(target, (int) DesignFiles.MAX_FILE_SIZE + 1))
                        : "");
            } catch (IOException e) {
                // A file that can't be read can't be told apart from another, so the answer counts for the name.
                asked.remove(target);
                System.getLogger(ProjectViewModel.class.getName())
                        .log(System.Logger.Level.DEBUG, "Couldn't read " + target, e);
            }
        }
    }

    /** A list of drives that can't be had leaves the save as it was asked for. */
    private boolean onDrive(Path target) {
        try {
            return volumes.drives().stream().anyMatch(drive -> target.startsWith(drive.path()));
        } catch (IOException e) {
            System.getLogger(ProjectViewModel.class.getName())
                    .log(System.Logger.Level.DEBUG, "The drives weren't listed", e);
            return false;
        }
    }

    private static boolean samePlace(Path target, Path file) {
        try {
            return target.equals(file)
                    || Files.exists(target) && Files.exists(file) && Files.isSameFile(target, file);
        } catch (IOException e) {
            return false;
        }
    }

    /** Whether the project file is still as it was opened or last saved. */
    private static boolean stillHolds(ProjectOnDisk opened) {
        try {
            return ProjectFiles.digest(ProjectFiles.load(opened.file())).equals(opened.digest());
        } catch (IOException | DesignFormatException e) {
            return false;
        }
    }

    private void remember(Path file) {
        // Another start of the app may have written the list since it was read.
        keep(Stream.of(Stream.of(file), load().stream(), recent.get().stream())
                .flatMap(files -> files)
                .distinct()
                .limit(MOST_RECENT)
                .toList());
    }

    private void keep(List<Path> next) {
        recent.set(List.copyOf(next));
        Properties values = new Properties();
        for (int i = 0; i < next.size(); i++) {
            values.setProperty("recent." + i, next.get(i).toString());
        }
        try {
            store.save(SETTINGS, values);
        } catch (IOException e) {
            System.getLogger(ProjectViewModel.class.getName())
                    .log(System.Logger.Level.WARNING, "The list of the last projects wasn't kept", e);
        }
        lookForFolder();
    }

    private List<Path> load() {
        Properties values = store.load(SETTINGS);
        List<Path> files = new ArrayList<>();
        for (int i = 0; i < MOST_RECENT; i++) {
            String value = values.getProperty("recent." + i);
            if (value != null) {
                try {
                    files.add(Path.of(value));
                } catch (InvalidPathException e) {
                    System.getLogger(ProjectViewModel.class.getName())
                            .log(System.Logger.Level.DEBUG, "Not a file name: " + value, e);
                }
            }
        }
        return List.copyOf(files);
    }
}
