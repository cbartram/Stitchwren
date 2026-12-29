// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import io.github.cbartram.stitchwren.files.ProjectFiles;
import io.github.cbartram.stitchwren.formats.DesignCodecs;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Finds the designs in the library folders and their subfolders. It only reads names, sizes and times, never the files.
 *
 * <p>One scan lists every real folder once, so links that lead back can't make it run forever, and folders that
 * contain each other show nothing twice. Linked folders come after all others, which shows a design under its own
 * path where there is a choice.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class FolderScanner {
    /** A guard for file systems that don't tell the real path of a link. */
    private static final int MAX_DEPTH = 64;

    private record Folder(Path path, int depth, Path root) {
    }

    /**
     * @param found   gets every design
     * @param stopped ends the scan as soon as it says true
     * @return why a folder, or a part of it, can't be shown, at most one entry for each of the roots
     */
    public static List<FolderProblem> scan(List<Path> roots, Consumer<DesignFile> found, BooleanSupplier stopped) {
        Deque<Folder> folders = new ArrayDeque<>();
        Deque<Folder> linked = new ArrayDeque<>();
        Map<Path, String> problems = new LinkedHashMap<>();
        Map<Path, List<String>> skipped = new LinkedHashMap<>();
        for (Path root : roots) {
            try {
                if (Files.readAttributes(root, BasicFileAttributes.class).isDirectory()) {
                    folders.add(new Folder(root, 0, root));
                } else {
                    problems.put(root, "This is no longer a folder.");
                }
            } catch (NoSuchFileException e) {
                problems.put(root, "This folder isn't there. It may have been moved or deleted, "
                        + "or its drive isn't connected.");
            } catch (IOException e) {
                problems.put(root, unreadable(e));
            }
        }
        Set<Object> listed = new HashSet<>();
        while (!stopped.getAsBoolean() && !(folders.isEmpty() && linked.isEmpty())) {
            Folder folder = folders.isEmpty() ? linked.remove() : folders.remove();
            if (!listed.add(identity(folder.path()))) {
                continue;
            }
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder.path())) {
                for (Path entry : entries) {
                    if (stopped.getAsBoolean()) {
                        break;
                    }
                    visit(entry, folder, folders, linked, found);
                }
            } catch (IOException | DirectoryIteratorException e) {
                if (folder.depth() == 0) {
                    problems.put(folder.root(), unreadable(e instanceof DirectoryIteratorException wrapped
                            ? wrapped.getCause() : (IOException) e));
                } else {
                    skipped.computeIfAbsent(folder.root(), _ -> new ArrayList<>())
                            .add(String.valueOf(folder.path().getFileName()));
                }
            }
        }
        skipped.forEach((root, names) -> problems.putIfAbsent(root, names.size() == 1
                ? "The folder " + names.getFirst() + " inside it can't be read."
                : names.size() + " folders inside it can't be read, such as " + names.getFirst() + "."));
        return problems.entrySet().stream()
                .map(problem -> new FolderProblem(problem.getKey(), problem.getValue()))
                .toList();
    }

    /** A {@code ._} file holds what a Mac keeps about another file, whatever its ending says. */
    static boolean isDesign(String name) {
        return !name.startsWith("._") && (ProjectFiles.isProject(name)
                || name.lastIndexOf('.') >= 0 && DesignCodecs.forFileName(name).isPresent());
    }

    private static void visit(Path entry, Folder parent, Deque<Folder> folders, Deque<Folder> linked,
                              Consumer<DesignFile> found) {
        BasicFileAttributes attributes;
        boolean link = false;
        try {
            attributes = Files.readAttributes(entry, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            // A junction on Windows is not a symbolic link but "other".
            link = attributes.isSymbolicLink() || attributes.isOther();
            if (link) {
                attributes = Files.readAttributes(entry, BasicFileAttributes.class);
            }
        } catch (IOException e) {
            // A link to nothing, or an entry that went away. A design name still gets its card.
            if (isDesign(String.valueOf(entry.getFileName()))) {
                found.accept(new DesignFile(entry, 0, 0));
            }
            return;
        }
        if (attributes.isDirectory()) {
            if (parent.depth() < MAX_DEPTH) {
                (link ? linked : folders).add(new Folder(entry, parent.depth() + 1, parent.root()));
            }
        } else if (isDesign(String.valueOf(entry.getFileName()))) {
            found.accept(new DesignFile(entry, attributes.size(), attributes.lastModifiedTime().toMillis()));
        }
    }

    /**
     * The same for every way to reach a folder. Windows has no file key, so there it is the real path, in the
     * spelling of the disk.
     */
    private static Object identity(Path folder) {
        try {
            Object key = Files.readAttributes(folder, BasicFileAttributes.class).fileKey();
            return key != null ? key : folder.toRealPath();
        } catch (IOException e) {
            return folder.toAbsolutePath().normalize();
        }
    }

    private static String unreadable(IOException e) {
        return e instanceof AccessDeniedException ? "The computer doesn't allow reading this folder."
                : "This folder can't be read. Its drive may have been removed.";
    }
}
