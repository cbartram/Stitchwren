// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.files.DesignFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LibraryViewModelTest {
    @TempDir
    Path temporary;

    private SettingsStore store() {
        return new SettingsStore(Optional.of(temporary.resolve("settings")));
    }

    private LibraryViewModel library(Executor background) {
        return new LibraryViewModel(store(), background, Runnable::run);
    }

    private static List<String> names(LibraryViewModel library) {
        return library.designsProperty().get().stream().map(DesignFile::name).toList();
    }

    private Path designs(String... names) throws IOException {
        Path folder = Files.createDirectories(temporary.resolve("designs"));
        for (String name : names) {
            Designs.write(folder.resolve(name), 10);
        }
        return folder;
    }

    @Test
    void remembersFoldersAndTheOrder() throws IOException {
        Path folder = designs("a.pes");
        LibraryViewModel first = library(Runnable::run);
        first.add(folder);
        first.orderProperty().set(SortOrder.NEWEST);

        LibraryViewModel second = library(Runnable::run);
        second.restart();

        assertEquals(List.of(folder), second.foldersProperty().get());
        assertEquals(SortOrder.NEWEST, second.orderProperty().get());
        assertEquals(List.of("a.pes"), names(second));
    }

    @Test
    void searchesAndSorts() throws IOException {
        Path folder = designs("Rose.pes", "apple.pes", "rosemary.dst");
        Files.setLastModifiedTime(folder.resolve("Rose.pes"), FileTime.fromMillis(3000));
        Files.setLastModifiedTime(folder.resolve("apple.pes"), FileTime.fromMillis(2000));
        Files.setLastModifiedTime(folder.resolve("rosemary.dst"), FileTime.fromMillis(1000));
        LibraryViewModel library = library(Runnable::run);
        library.add(folder);
        assertEquals(List.of("apple.pes", "Rose.pes", "rosemary.dst"), names(library));

        library.orderProperty().set(SortOrder.NEWEST);
        assertEquals(List.of("Rose.pes", "apple.pes", "rosemary.dst"), names(library));

        library.searchProperty().set("ROSE");
        assertEquals(List.of("Rose.pes", "rosemary.dst"), names(library));
        assertEquals(3, library.totalProperty().get());
    }

    @Test
    void findsAccentedNamesHoweverTheyAreStored() throws IOException {
        // The first as a Mac stores it: the letter, then the accent. The second with the two in one.
        String apart = "Rose\u0301 1.pes";
        String joined = "ros\u00e9 2.pes";
        LibraryViewModel library = library(Runnable::run);
        library.add(designs(apart, joined, "tulip.pes"));

        for (String typed : List.of("rose", "ros\u00e9", "rose\u0301", "ROS\u00c9")) {
            library.searchProperty().set(typed);
            assertEquals(2, names(library).size(), typed);
        }
    }

    @Test
    void aRefreshThatFindsNothingNewStaysQuiet() throws IOException {
        Path folder = designs("a.pes");
        Deque<Runnable> waiting = new ArrayDeque<>();
        LibraryViewModel library = library(waiting::add);
        library.add(folder);
        waiting.remove().run();
        List<LibraryViewModel.Scan> states = new ArrayList<>();
        library.scanProperty().addListener((_, _, state) -> states.add(state));

        library.refresh();
        waiting.remove().run();
        assertEquals(List.of(LibraryViewModel.Scan.REFRESHING, LibraryViewModel.Scan.DONE), states);

        states.clear();
        Designs.write(folder.resolve("b.pes"), 10);
        library.refresh();
        waiting.remove().run();
        assertEquals(List.of(LibraryViewModel.Scan.REFRESHING, LibraryViewModel.Scan.RUNNING,
                LibraryViewModel.Scan.DONE), states);
    }

    @Test
    void twoWindowsDontForgetEachOthersFolders() throws IOException {
        Path first = Files.createDirectory(temporary.resolve("first"));
        Path second = Files.createDirectory(temporary.resolve("second"));
        Path third = Files.createDirectory(temporary.resolve("third"));
        LibraryViewModel one = library(Runnable::run);
        LibraryViewModel two = library(Runnable::run);

        one.add(first);
        two.add(second);
        one.add(third);
        assertEquals(List.of(first, second, third), library(Runnable::run).foldersProperty().get());

        two.remove(second);
        one.orderProperty().set(SortOrder.NEWEST);
        assertEquals(List.of(first, third), library(Runnable::run).foldersProperty().get());
    }

    @Test
    void noticesAddedChangedAndDeletedFiles() throws IOException {
        Path folder = designs("a.pes", "b.pes", "c.pes");
        LibraryViewModel library = library(Runnable::run);
        library.add(folder);
        DesignFile changed = library.designsProperty().get().get(0);
        DesignFile same = library.designsProperty().get().get(2);

        Designs.write(folder.resolve("a.pes"), 30);
        Files.setLastModifiedTime(folder.resolve("a.pes"), FileTime.fromMillis(changed.modified() + 5000));
        Files.delete(folder.resolve("b.pes"));
        Designs.write(folder.resolve("d.pes"), 10);
        library.refresh();

        assertEquals(List.of("a.pes", "c.pes", "d.pes"), names(library));
        assertTrue(!changed.equals(library.designsProperty().get().get(0)));
        assertEquals(same, library.designsProperty().get().get(1));
    }

    @Test
    void aChangedFileGetsANewThumbnailAndAnUnchangedOneIsNotReadAgain() throws IOException {
        Path folder = designs("a.pes");
        LibraryViewModel library = library(Runnable::run);
        library.add(folder);
        AtomicInteger reads = new AtomicInteger();
        ThumbnailLoader loader = new ThumbnailLoader(new Thumbnailer(file -> {
            reads.incrementAndGet();
            return DesignFiles.read(file);
        }), new ThumbnailCache(temporary.resolve("cache"), ThumbnailCache.MAX_BYTES), Runnable::run, Runnable::run, 1);
        List<Thumbnail> received = new ArrayList<>();
        loader.request(library.designsProperty().get().getFirst(), 80, received::add);

        library.refresh();
        loader.request(library.designsProperty().get().getFirst(), 80, received::add);
        assertEquals(1, reads.get());

        Designs.write(folder.resolve("a.pes"), 30);
        Files.setLastModifiedTime(folder.resolve("a.pes"), FileTime.fromMillis(1000));
        library.refresh();
        loader.request(library.designsProperty().get().getFirst(), 80, received::add);
        assertEquals(2, reads.get());
        assertEquals(3, received.size());
    }

    @Test
    void aBrokenFileAnEmptyFileAndAClosedFolderDontStopTheScan() throws IOException {
        Path folder = designs("good.pes", "closed/hidden.pes", "sub/also good.dst");
        Files.writeString(folder.resolve("broken.pes"), "junk");
        Files.createFile(folder.resolve("empty.pes"));
        Designs.readable(folder.resolve("closed"), false);
        try {
            LibraryViewModel library = library(Runnable::run);
            library.add(folder);

            assertTrue(names(library).containsAll(List.of("good.pes", "also good.dst", "broken.pes", "empty.pes")));
            assertEquals(LibraryViewModel.Scan.DONE, library.scanProperty().get());
            Thumbnailer thumbnailer = new Thumbnailer(DesignFiles::read);
            assertInstanceOf(Thumbnail.Broken.class, thumbnailer.draw(folder.resolve("broken.pes"), 80));
            assertInstanceOf(Thumbnail.Broken.class, thumbnailer.draw(folder.resolve("empty.pes"), 80));
            assertInstanceOf(Thumbnail.Picture.class, thumbnailer.draw(folder.resolve("good.pes"), 80));
        } finally {
            Designs.readable(folder.resolve("closed"), true);
        }
    }

    @Test
    void aMissingFolderStaysUntilRemovedAndRemovingDeletesNothing() throws IOException {
        Path folder = designs("a.pes");
        Path gone = temporary.resolve("gone");
        LibraryViewModel library = library(Runnable::run);
        library.add(folder);
        library.add(gone);

        assertEquals(List.of(folder, gone), library.foldersProperty().get());
        assertEquals(gone, library.problemsProperty().get().getFirst().folder());

        library.remove(gone);
        library.remove(folder);

        assertEquals(List.of(), library.foldersProperty().get());
        assertEquals(List.of(), library.problemsProperty().get());
        assertEquals(List.of(), names(library));
        assertTrue(Files.exists(folder.resolve("a.pes")));
    }

    @Test
    void aStoppedScanStaysStoppedUntilAskedAgain() throws IOException {
        Path folder = designs("a.pes");
        Deque<Runnable> waiting = new ArrayDeque<>();
        LibraryViewModel library = library(waiting::add);
        library.add(folder);
        assertEquals(LibraryViewModel.Scan.RUNNING, library.scanProperty().get());

        library.stop();
        waiting.remove().run();
        library.refresh();

        assertEquals(LibraryViewModel.Scan.STOPPED, library.scanProperty().get());
        assertEquals(List.of(), names(library));
        assertTrue(waiting.isEmpty());

        library.restart();
        waiting.remove().run();
        assertEquals(List.of("a.pes"), names(library));
    }

    @Test
    void aRefreshDuringAScanRunsAfterIt() throws IOException {
        Path folder = designs("a.pes");
        Deque<Runnable> waiting = new ArrayDeque<>();
        LibraryViewModel library = library(waiting::add);
        library.add(folder);
        library.refresh();

        waiting.remove().run();

        assertEquals(1, waiting.size());
    }
}
