// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.files.ProjectFiles;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/**
 * The library folders, the designs in them, and what of them to show. Every method is called on the user interface
 * thread, and every property changes on it. Scans run in the background and hand over what they find in batches.
 */
public final class LibraryViewModel {
    private static final String SETTINGS = "library";
    private static final int BATCH = 200;
    private static final long BATCH_TIME = TimeUnit.MILLISECONDS.toNanos(150);
    private static final Pattern ACCENTS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");

    public enum Scan {
        DONE, RUNNING,
        /** Looking for changes, and none found so far. Nothing needs to show it unless it takes long. */
        REFRESHING,
        /** Stopped by the person. Nothing is scanned again until they ask for it. */
        STOPPED
    }

    private final SettingsStore store;
    private final Executor background;
    private final Executor userInterface;
    private final ReadOnlyObjectWrapper<List<Path>> folders = new ReadOnlyObjectWrapper<>(List.of());
    private final ReadOnlyObjectWrapper<List<FolderProblem>> problems = new ReadOnlyObjectWrapper<>(List.of());
    private final ReadOnlyObjectWrapper<List<DesignFile>> designs = new ReadOnlyObjectWrapper<>(List.of());
    private final ReadOnlyIntegerWrapper total = new ReadOnlyIntegerWrapper();
    private final ReadOnlyIntegerWrapper projects = new ReadOnlyIntegerWrapper();
    private final ReadOnlyObjectWrapper<Scan> scan = new ReadOnlyObjectWrapper<>(Scan.DONE);
    private final StringProperty search = new SimpleStringProperty("");
    private final ObjectProperty<SortOrder> order = new SimpleObjectProperty<>(SortOrder.NAME);
    private final Map<Path, DesignFile> all = new HashMap<>();
    /** Ends the running scan, and marks what it still sends as old. */
    private AtomicBoolean running;
    private boolean again;

    public LibraryViewModel(SettingsStore store, Executor background, Executor userInterface) {
        this.store = store;
        this.background = background;
        this.userInterface = userInterface;
        load();
        search.addListener(_ -> publish());
        order.addListener(_ -> {
            publish();
            folders.set(List.copyOf(storedFolders()));
            save();
        });
    }

    /** Remembers a folder and scans it. */
    public void add(Path folder) {
        Path added = folder.toAbsolutePath().normalize();
        List<Path> next = storedFolders();
        if (!next.contains(added)) {
            next.add(added);
        }
        folders.set(List.copyOf(next));
        save();
        restart();
    }

    /** Takes a folder out of the library. Nothing on the disk is touched. */
    public void remove(Path folder) {
        if (!folders.get().contains(folder)) {
            return;
        }
        List<Path> next = storedFolders();
        next.remove(folder);
        folders.set(List.copyOf(next));
        save();
        problems.set(problems.get().stream().filter(problem -> !problem.folder().equals(folder)).toList());
        all.keySet().removeIf(file -> next.stream().noneMatch(file::startsWith));
        publish();
        restart();
    }

    /** Looks for added, changed and deleted files, unless the person stopped the scan. */
    public void refresh() {
        if (scanning()) {
            again = true;
        } else if (scan.get() == Scan.DONE) {
            start(Scan.REFRESHING);
        }
    }

    /** Scans from the start, also after a stop. */
    public void restart() {
        if (running != null) {
            running.set(true);
        }
        start(Scan.RUNNING);
    }

    /** Ends the running scan and keeps what it found. */
    public void stop() {
        if (scanning()) {
            running.set(true);
            running = null;
            again = false;
            scan.set(Scan.STOPPED);
        }
    }

    /** The designs that match the search, in the chosen order. */
    public ReadOnlyObjectProperty<List<DesignFile>> designsProperty() {
        return designs.getReadOnlyProperty();
    }

    /** How many of the designs are projects. It is up to date when {@link #totalProperty()} changes. */
    public ReadOnlyIntegerProperty projectsProperty() {
        return projects.getReadOnlyProperty();
    }

    /** How many designs were found, whatever the search says. */
    public ReadOnlyIntegerProperty totalProperty() {
        return total.getReadOnlyProperty();
    }

    public ReadOnlyObjectProperty<List<Path>> foldersProperty() {
        return folders.getReadOnlyProperty();
    }

    public ReadOnlyObjectProperty<List<FolderProblem>> problemsProperty() {
        return problems.getReadOnlyProperty();
    }

    public ReadOnlyObjectProperty<Scan> scanProperty() {
        return scan.getReadOnlyProperty();
    }

    public StringProperty searchProperty() {
        return search;
    }

    public ObjectProperty<SortOrder> orderProperty() {
        return order;
    }

    private boolean scanning() {
        return scan.get() == Scan.RUNNING || scan.get() == Scan.REFRESHING;
    }

    private void start(Scan kind) {
        again = false;
        if (folders.get().isEmpty()) {
            running = null;
            all.clear();
            publish();
            scan.set(Scan.DONE);
            return;
        }
        AtomicBoolean cancelled = new AtomicBoolean();
        running = cancelled;
        scan.set(kind);
        List<Path> roots = folders.get();
        background.execute(() -> scan(roots, cancelled));
    }

    private void scan(List<Path> roots, AtomicBoolean cancelled) {
        Set<Path> seen = new HashSet<>();
        List<FolderProblem> failed = new ArrayList<>();
        List<DesignFile> batch = new ArrayList<>();
        long[] sent = {System.nanoTime()};
        boolean completed = false;
        try {
            failed.addAll(FolderScanner.scan(roots, design -> {
                seen.add(design.file());
                batch.add(design);
                if (batch.size() >= BATCH || System.nanoTime() - sent[0] >= BATCH_TIME) {
                    send(batch, cancelled);
                    sent[0] = System.nanoTime();
                }
            }, cancelled::get));
            completed = true;
        } finally {
            boolean complete = completed;
            send(batch, cancelled);
            userInterface.execute(() -> finish(cancelled, complete, seen, failed));
        }
    }

    private void send(List<DesignFile> batch, AtomicBoolean cancelled) {
        if (batch.isEmpty()) {
            return;
        }
        List<DesignFile> found = List.copyOf(batch);
        batch.clear();
        userInterface.execute(() -> {
            if (cancelled != running) {
                return;
            }
            boolean changed = false;
            for (DesignFile design : found) {
                changed |= !design.equals(all.put(design.file(), design));
            }
            if (changed) {
                scan.set(Scan.RUNNING);
                publish();
            }
        });
    }

    /** After a complete scan, what it didn't see is gone. */
    private void finish(AtomicBoolean cancelled, boolean complete, Set<Path> seen, List<FolderProblem> failed) {
        if (cancelled != running) {
            return;
        }
        running = null;
        if (complete) {
            if (all.keySet().retainAll(seen)) {
                publish();
            }
            if (!failed.equals(problems.get())) {
                problems.set(List.copyOf(failed));
            }
        }
        scan.set(Scan.DONE);
        if (again) {
            start(Scan.REFRESHING);
        }
    }

    private void publish() {
        String wanted = search.get() == null ? "" : fold(search.get().strip());
        List<DesignFile> shown = all.values().stream()
                .filter(design -> wanted.isEmpty() || fold(design.name()).contains(wanted))
                .sorted(order.get().comparator())
                .toList();
        projects.set((int) all.values().stream().filter(design -> ProjectFiles.isProject(design.name())).count());
        total.set(all.size());
        designs.set(shown);
    }

    /**
     * Lower case without accents. A Mac often stores an accented letter as the letter followed by the accent, and
     * someone who types no accent still finds the name.
     */
    private static String fold(String text) {
        return ACCENTS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("")
                .toLowerCase(Locale.ROOT);
    }

    private void load() {
        Properties values = store.load(SETTINGS);
        folders.set(List.copyOf(readFolders(values)));
        for (SortOrder known : SortOrder.values()) {
            if (known.name().equals(values.getProperty("order"))) {
                order.set(known);
            }
        }
    }

    /**
     * The folders to change. Another window may have added or removed some, so they are read again before every
     * change. Without saved values they are the ones in this window.
     */
    private List<Path> storedFolders() {
        Properties values = store.load(SETTINGS);
        return values.isEmpty() ? new ArrayList<>(folders.get()) : readFolders(values);
    }

    private static List<Path> readFolders(Properties values) {
        List<Path> read = new ArrayList<>();
        for (int i = 0; values.containsKey("folder." + i); i++) {
            try {
                read.add(Path.of(values.getProperty("folder." + i)));
            } catch (InvalidPathException e) {
                System.getLogger(LibraryViewModel.class.getName())
                        .log(System.Logger.Level.WARNING, "A library folder has an impossible name", e);
            }
        }
        return read;
    }

    private void save() {
        Properties values = new Properties();
        for (int i = 0; i < folders.get().size(); i++) {
            values.setProperty("folder." + i, folders.get().get(i).toString());
        }
        values.setProperty("order", order.get().name());
        try {
            store.save(SETTINGS, values);
        } catch (IOException e) {
            System.getLogger(LibraryViewModel.class.getName())
                    .log(System.Logger.Level.WARNING, "The library folders weren't saved", e);
        }
    }
}
