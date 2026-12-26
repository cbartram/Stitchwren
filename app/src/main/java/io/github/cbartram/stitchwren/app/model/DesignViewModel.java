// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.app.recolor.ChartMatch;
import io.github.cbartram.stitchwren.app.recolor.Recolor;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.DesignCodecs;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

/**
 * The open design and the selected block. Every method is called on the user interface thread, and every property
 * changes on it.
 */
public final class DesignViewModel {
    /** The value of the selected block when no block is selected. */
    public static final int NO_BLOCK = -1;

    private final DesignReader reader;
    private final Executor background;
    private final Executor userInterface;
    private final ReadOnlyObjectWrapper<OpenDesign> design = new ReadOnlyObjectWrapper<>(this, "design");
    private final ReadOnlyObjectWrapper<StitchPlan> plan = new ReadOnlyObjectWrapper<>(this, "plan");
    private final ReadOnlyIntegerWrapper selectedBlock = new ReadOnlyIntegerWrapper(this, "selectedBlock", NO_BLOCK);
    private final ReadOnlyObjectWrapper<Problem> problem = new ReadOnlyObjectWrapper<>(this, "problem");
    private final ReadOnlyBooleanWrapper loading = new ReadOnlyBooleanWrapper(this, "loading");
    private final ReadOnlyBooleanWrapper recolored = new ReadOnlyBooleanWrapper(this, "recolored");
    private final ReadOnlyObjectWrapper<List<String>> fixed = new ReadOnlyObjectWrapper<>(this, "fixed", List.of());
    private Recolor recolor = Recolor.NONE;
    /** The fixes that were applied, in their order. They are made again on top of the chosen threads. */
    private final List<Finding> fixes = new ArrayList<>();
    /** For each block of the shown plan, the blocks of the design as read that it is made of. */
    private List<List<Integer>> origins = List.of();
    private long latestRequest;
    /** The plan that was last saved with its threads, or null when this design wasn't saved like that. */
    private StitchPlan savedPlan;
    /** The plan that was last saved to a file without threads, or null. */
    private StitchPlan savedWithoutThreads;
    /** The opened file once a save replaced it, or null. It then doesn't hold the design as read anymore. */
    private Path replacedFile;
    private Predicate<Unsaved> discard = _ -> true;
    private boolean asking;

    /**
     * What would be lost with the open design.
     *
     * @param design  the name of the design
     * @param changes the changes that were made to it, one line each
     */
    public record Unsaved(String design, List<String> changes) {
    }

    /**
     * @param background    runs the reading of files
     * @param userInterface runs what changes the properties
     */
    public DesignViewModel(DesignReader reader, Executor background, Executor userInterface) {
        this.reader = reader;
        this.background = background;
        this.userInterface = userInterface;
    }

    /**
     * Reads a file in the background and shows it. When it can't be read, the design that is open stays and
     * {@link #problemProperty()} says why. It also stays when it has unsaved changes and the answer is to keep them.
     * A file that is asked for later always wins over this one.
     */
    public void open(Path file) {
        long request = ++latestRequest;
        problem.set(null);
        loading.set(true);
        background.execute(() -> {
            Result result = read(file);
            userInterface.execute(() -> finish(request, result));
        });
    }

    /** Opens what was dropped on the window or named on the command line, which has to be a single file. */
    public void open(List<Path> files) {
        if (files.size() == 1) {
            open(files.getFirst());
        } else if (!files.isEmpty()) {
            problem.set(new Problem("Open one design at a time",
                    "You chose " + files.size() + " files. Choose just one of them."));
        }
    }

    /** @param question answers whether unsaved changes may be lost. Without one, nobody is asked */
    public void askBeforeDiscarding(Predicate<Unsaved> question) {
        discard = question;
    }

    /**
     * Takes note that a plan of the open design was saved.
     *
     * @param withThreads whether the file holds the threads. A DST file doesn't
     * @param replaced    the opened file when the save replaced it, or null
     */
    public void saved(StitchPlan written, boolean withThreads, Path replaced) {
        if (replaced != null) {
            replacedFile = replaced;
        }
        if (withThreads) {
            savedPlan = written;
        } else {
            savedWithoutThreads = written;
        }
    }

    /**
     * The changes that would be lost now. There are none when the plan is as it was last saved, or as the design was
     * read while the opened file still holds that. A save without threads counts for everything but changed threads.
     */
    public Optional<Unsaved> unsavedChanges() {
        OpenDesign open = design.get();
        if (open == null || plan.get().equals(savedPlan)) {
            return Optional.empty();
        }
        boolean replaced = open.file().equals(replacedFile);
        if (!replaced && plan.get().equals(open.plan())) {
            return Optional.empty();
        }
        boolean threads = !recolor.apply(open.plan()).equals(open.plan());
        boolean stitchesSaved = plan.get().equals(savedWithoutThreads);
        if (stitchesSaved && !threads) {
            return Optional.empty();
        }
        List<String> changes = new ArrayList<>();
        if (replaced && !stitchesSaved) {
            changes.add("What is on screen now. You saved over the file you opened, and it holds something else");
        } else if (threads) {
            changes.add("The threads that you changed"
                    + (stitchesSaved ? ". A DST file holds no colors, so save as PES to keep them" : ""));
        }
        if (!stitchesSaved && !replaced) {
            fixed.get().forEach(fix -> changes.add("The fix \"" + fix + "\""));
        }
        return Optional.of(new Unsaved(open.name(), List.copyOf(changes)));
    }

    /**
     * Whether the open design may go, as when the app closes. Asks when changes would be lost. While that question is
     * open, the answer to another one is no.
     */
    public boolean mayDiscard() {
        Optional<Unsaved> lost = unsavedChanges();
        if (lost.isEmpty()) {
            return true;
        }
        if (asking) {
            return false;
        }
        asking = true;
        try {
            return discard.test(lost.get());
        } finally {
            asking = false;
        }
    }

    /** Selects a block, counted from 0 in sewing order. A number without a block selects nothing. */
    public void select(int block) {
        selectedBlock.set(block >= 0 && block < blockCount() ? block : NO_BLOCK);
    }

    /**
     * Selects the block that is a number of steps after the selected one, and stops at the first and the last. With
     * nothing selected, a step forward starts at the first block and a step back at the last.
     */
    public void moveSelection(int steps) {
        int count = blockCount();
        if (count == 0 || steps == 0) {
            return;
        }
        int from = selectedBlock.get();
        if (from == NO_BLOCK) {
            from = steps > 0 ? -1 : count;
        }
        select(Math.clamp((long) from + steps, 0, count - 1));
    }

    /** Sews one block with another thread. A number without a block changes nothing. */
    public void recolorBlock(int block, ThreadColor thread) {
        if (block >= 0 && block < blockCount()) {
            show(recolor.with(design.get().plan(), origins.get(block), thread));
        }
    }

    /** Sews every block that now has the same thread as this one with another thread. */
    public void recolorThread(int block, ThreadColor thread) {
        if (block >= 0 && block < blockCount()) {
            List<Integer> blocks = Recolor.sameThread(plan.get(), block).stream()
                    .flatMap(same -> origins.get(same).stream())
                    .toList();
            show(recolor.with(design.get().plan(), blocks, thread));
        }
    }

    /** Takes over a suggestion, unless the plan it was made for isn't shown any more. */
    public void applyMatch(ChartMatch match) {
        if (match.before() == plan.get()) {
            show(recolor.swapped(design.get().plan(), match.swaps()));
        }
    }

    /**
     * Applies the fix of a finding, unless the plan it was found in isn't shown any more. The fix stays when the colors
     * change or are reset, so that neither brings back the problem.
     *
     * @param checked the plan that was checked
     * @return whether the fix was applied
     */
    public boolean applyFix(Finding finding, StitchPlan checked) {
        if (checked == null || checked != plan.get() || finding.fix().isEmpty()) {
            return false;
        }
        fixes.add(finding);
        rebuild();
        return true;
    }

    /** Takes back the last fix. The chosen threads stay. */
    public void undoFix() {
        if (!fixes.isEmpty()) {
            fixes.removeLast();
            rebuild();
        }
    }

    /** The names of the applied fixes, the last one at the end. */
    public ReadOnlyObjectProperty<List<String>> fixedProperty() {
        return fixed.getReadOnlyProperty();
    }

    /** Goes back to the threads that the design was read with. Applied fixes stay. */
    public void resetColors() {
        if (design.get() != null) {
            show(Recolor.NONE);
        }
    }

    /** Whether any block has another thread than it was read with. */
    public ReadOnlyBooleanProperty recoloredProperty() {
        return recolored.getReadOnlyProperty();
    }

    public void dismissProblem() {
        problem.set(null);
    }

    /** The design as read, or null before the first one is open. */
    public ReadOnlyObjectProperty<OpenDesign> designProperty() {
        return design.getReadOnlyProperty();
    }

    public Optional<OpenDesign> design() {
        return Optional.ofNullable(design.get());
    }

    /**
     * The plan to show and to save, or null before the first design is open. It is the design as read with the chosen
     * threads and the applied fixes, and it changes after {@link #designProperty()}.
     */
    public ReadOnlyObjectProperty<StitchPlan> planProperty() {
        return plan.getReadOnlyProperty();
    }

    public ReadOnlyIntegerProperty selectedBlockProperty() {
        return selectedBlock.getReadOnlyProperty();
    }

    public ReadOnlyObjectProperty<Problem> problemProperty() {
        return problem.getReadOnlyProperty();
    }

    public ReadOnlyBooleanProperty loadingProperty() {
        return loading.getReadOnlyProperty();
    }

    private int blockCount() {
        return plan.get() == null ? 0 : plan.get().blocks().size();
    }

    private void show(Recolor next) {
        if (!next.equals(recolor)) {
            recolor = next;
            recolored.set(!next.threads().isEmpty());
            rebuild();
        }
    }

    /** The design as read, with the chosen threads and then the fixes. */
    private void rebuild() {
        StitchPlan next = recolor.apply(design.get().plan());
        List<List<Integer>> from = unchanged(next);
        for (Finding finding : fixes) {
            StitchPlan after = finding.fix().orElseThrow().apply(next);
            from = follow(from, finding.code(), next, after);
            next = after;
        }
        origins = from;
        fixed.set(fixes.stream().map(finding -> finding.fix().orElseThrow().label()).toList());
        showPlan(next);
    }

    private static List<List<Integer>> unchanged(StitchPlan plan) {
        return IntStream.range(0, plan.blocks().size()).mapToObj(List::of).toList();
    }

    /** Where the blocks come from after a fix. Only removing and joining blocks change which blocks there are. */
    private static List<List<Integer>> follow(List<List<Integer>> from, String code, StitchPlan before,
                                              StitchPlan after) {
        if (before.blocks().size() == after.blocks().size()) {
            return from;
        }
        List<List<Integer>> next = new ArrayList<>();
        ThreadColor last = null;
        for (int i = 0; i < before.blocks().size(); i++) {
            StitchBlock block = before.blocks().get(i);
            if (code.equals("EMPTY_BLOCK")) {
                if (block.stitchCount() > 0) {
                    next.add(from.get(i));
                }
            } else if (block.thread().equals(last)) {
                next.getLast().addAll(from.get(i));
            } else {
                next.add(new ArrayList<>(from.get(i)));
                last = block.thread();
            }
        }
        return next;
    }

    /**
     * The one place where the plan changes. The selected block stays when the new plan has it, and nothing is selected
     * when it doesn't. The selection goes first, so that nobody sees a block that the plan hasn't got.
     */
    void showPlan(StitchPlan next) {
        if (selectedBlock.get() >= next.blocks().size()) {
            selectedBlock.set(NO_BLOCK);
        }
        plan.set(next);
    }

    private void finish(long request, Result result) {
        if (request != latestRequest) {
            return;
        }
        loading.set(false);
        switch (result) {
            case Result.Read(OpenDesign read) -> {
                // Asked now, so that a file that can't be read asks nothing. Another file may be asked for meanwhile.
                if (!mayDiscard() || request != latestRequest) {
                    return;
                }
                savedPlan = null;
                savedWithoutThreads = null;
                replacedFile = null;
                selectedBlock.set(NO_BLOCK);
                recolor = Recolor.NONE;
                recolored.set(false);
                fixes.clear();
                fixed.set(List.of());
                origins = unchanged(read.plan());
                design.set(read);
                showPlan(read.plan());
            }
            case Result.Failed(Problem failure) -> problem.set(failure);
        }
    }

    private Result read(Path file) {
        String name = file.getFileName() == null ? file.toString() : file.getFileName().toString();
        String title = name + " can't be opened";
        try {
            if (Files.notExists(file)) {
                return failed(title, "The file isn't there. It may have been moved, renamed or deleted.");
            }
            if (Files.isDirectory(file)) {
                return failed(title, "This is a folder. Choose a single .pes or .dst file.");
            }
            if (DesignCodecs.forFileName(name).isEmpty()) {
                return failed(title, "Stitchwren opens .pes and .dst files only.");
            }
            if (Files.size(file) == 0) {
                return failed(title, "The file is empty. Try to copy or download it again.");
            }
            if (Files.size(file) > DesignFiles.MAX_FILE_SIZE) {
                return failed(title, "The file is too large to be an embroidery design.");
            }
            DecodedDesign decoded = reader.read(file);
            return new Result.Read(new OpenDesign(decoded.plan(), name, file, decoded.warnings()));
        } catch (DesignFormatException e) {
            return failed(title, damage(e.getMessage()));
        } catch (NoSuchFileException e) {
            return failed(title, "The file isn't there. It may have been moved, renamed or deleted.");
        } catch (FileSystemException e) {
            return failed(title, "The computer didn't allow reading it. Another program may be using it.");
        } catch (IOException e) {
            return failed(title, sentence(e.getMessage()));
        } catch (RuntimeException e) {
            // A fault in a reader must not leave the window waiting forever.
            System.getLogger(DesignViewModel.class.getName())
                    .log(System.Logger.Level.ERROR, "Reading " + file + " failed", e);
            return failed(title, "Stitchwren ran into a fault while reading it.");
        }
    }

    private static Result failed(String title, String detail) {
        return new Result.Failed(new Problem(title, detail));
    }

    /** What the reader found says it by itself, unless it only says that the file is broken or of another kind. */
    private static String damage(String found) {
        boolean general = found == null || found.isBlank() || found.equals("The file is damaged or incomplete")
                || found.startsWith("This isn't a ");
        return general ? "The file is damaged, or it isn't really a design." : sentence(found);
    }

    private static String sentence(String message) {
        if (message == null || message.isBlank()) {
            return "";
        }
        String text = Character.toUpperCase(message.charAt(0)) + message.substring(1);
        return text.endsWith(".") ? text : text + ".";
    }

    private sealed interface Result {
        record Read(OpenDesign design) implements Result {
        }

        record Failed(Problem problem) implements Result {
        }
    }
}
