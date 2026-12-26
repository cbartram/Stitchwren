// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.app.recolor.ChartMatch;
import io.github.cbartram.stitchwren.app.recolor.Recolor;
import io.github.cbartram.stitchwren.core.StitchPlan;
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
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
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
    private Recolor recolor = Recolor.NONE;
    private long latestRequest;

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
     * {@link #problemProperty()} says why. A file that is asked for later always wins over this one.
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
            show(recolor.with(design.get().plan(), List.of(block), thread));
        }
    }

    /** Sews every block that now has the same thread as this one with another thread. */
    public void recolorThread(int block, ThreadColor thread) {
        if (block >= 0 && block < blockCount()) {
            show(recolor.with(design.get().plan(), Recolor.sameThread(plan.get(), block), thread));
        }
    }

    /** Takes over a suggestion, unless the plan it was made for isn't shown any more. */
    public void applyMatch(ChartMatch match) {
        if (match.before() == plan.get()) {
            show(recolor.swapped(design.get().plan(), match.swaps()));
        }
    }

    /** Goes back to the threads that the design was read with. */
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
     * threads, and it changes after {@link #designProperty()}.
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
            showPlan(next.apply(design.get().plan()));
        }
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
                selectedBlock.set(NO_BLOCK);
                recolor = Recolor.NONE;
                recolored.set(false);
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
            return failed(title, "The file is damaged, or it isn't really a design. " + sentence(e.getMessage()));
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
