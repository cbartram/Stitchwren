// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import io.github.cbartram.stitchwren.files.ProjectFiles;
import io.github.cbartram.stitchwren.formats.DesignCodecs;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * What a drop of files does, and the words that say so while they are over the window. With a layout open, a drop onto
 * the hoop adds, and a drop elsewhere opens. A project is always opened. Files that are neither designs nor projects
 * are left out, and named.
 *
 * @param files what is added or opened
 */
public record DropRule(Kind kind, String words, List<Path> files) {
    public enum Kind {
        OPEN, ADD, NOTHING
    }

    private static final int NAMED = 2;

    /**
     * @param open        whether a design or project is open
     * @param onHoop      whether the files are over the hoop
     * @param fromLibrary whether a card of the library is dragged, which is only ever put onto the hoop
     */
    public static DropRule of(List<Path> dragged, boolean open, boolean onHoop, boolean fromLibrary) {
        if (dragged.isEmpty() || fromLibrary && !onHoop) {
            return new DropRule(Kind.NOTHING, fromLibrary ? "Drop on the hoop to add it" : "", List.of());
        }
        List<Path> usable = new ArrayList<>();
        List<Path> left = new ArrayList<>();
        boolean project = false;
        for (Path file : dragged) {
            boolean isProject = ProjectFiles.isProject(name(file));
            if (!Files.isDirectory(file) && (isProject || DesignCodecs.forFileName(name(file)).isPresent())) {
                usable.add(file);
                project |= isProject;
            } else {
                left.add(file);
            }
        }
        if (usable.isEmpty()) {
            return new DropRule(Kind.NOTHING, named(left) + (left.size() == 1 ? " is not a design" : " are not designs")
                    + ". Stitchwren takes .pes, .dst and .stitchwren files.", List.of());
        }
        String out = left.isEmpty() ? "" : " " + named(left) + (left.size() == 1 ? " is" : " are") + " left out.";
        String what = usable.size() == 1 ? name(usable.getFirst()) : usable.size() + " designs";
        if (open && onHoop && !project) {
            return new DropRule(Kind.ADD, "Drop to add " + what + " to the hoop." + out, List.copyOf(usable));
        }
        if (usable.size() > 1) {
            String why = open && !project
                    ? "Drop on the hoop to add " + what + ". Only one design can be opened at a time."
                    : "Only one design or project can be opened at a time.";
            return new DropRule(Kind.OPEN, why + out, List.copyOf(usable));
        }
        String words = !open ? "Drop to open " + what + "."
                : project ? "Drop to open the project " + what + ". It replaces what is in the hoop."
                : "Drop to open " + what + ". It replaces what is in the hoop. To add it, drop it on the hoop.";
        return new DropRule(Kind.OPEN, words + out, List.copyOf(usable));
    }

    private static String name(Path file) {
        return file.getFileName() == null ? file.toString() : file.getFileName().toString();
    }

    private static String named(List<Path> files) {
        if (files.size() == 1) {
            return name(files.getFirst());
        }
        if (files.size() == NAMED) {
            return name(files.getFirst()) + " and " + name(files.getLast());
        }
        return name(files.getFirst()) + " and " + (files.size() - 1) + " more files";
    }
}
