// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.app.recolor.ChartMatch;
import io.github.cbartram.stitchwren.app.recolor.Recolor;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.document.BlockRef;
import io.github.cbartram.stitchwren.engine.document.DesignObject;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.FileBytes;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.SourceFile;
import io.github.cbartram.stitchwren.engine.document.Stitched;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Fix;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.DesignCodecs;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

/**
 * The open design and the selected block. What a person changes is kept in a {@link Document}, and the plan is worked
 * out from it. Every method is called on the user interface thread, and every property changes on it.
 */
public final class DesignViewModel {
    /** The value of the selected block when no block is selected. */
    public static final int NO_BLOCK = -1;
    /**
     * A plan with up to this many stitches is worked out at once. A larger one that needs work on its points is worked
     * out in the background.
     */
    static final int QUICK_STITCHES = 20_000;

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
    private final ReadOnlyObjectWrapper<Document> document =
            new ReadOnlyObjectWrapper<>(this, "document", Document.EMPTY);
    private final ReadOnlyBooleanWrapper working = new ReadOnlyBooleanWrapper(this, "working");
    /** The document of the design that was opened, before any change, and its plan. */
    private Document asOpened = Document.EMPTY;
    private Stitched asRead = Stitched.EMPTY;
    /** For each block of the shown plan, the source blocks that it is made of. */
    private List<List<BlockRef>> origins = List.of();
    /** The document that the shown plan was worked out from. */
    private Document shownDocument = Document.EMPTY;
    /** The changes since then whose plan isn't there yet, the oldest first. */
    private final Deque<Document> unshown = new ArrayDeque<>();
    /** Works out the plan of a document. */
    private final Function<Document, Stitched> chain;
    /** Whether the shown plan is one of an older document. */
    private boolean behind;
    private long latestRequest;
    /** Read in the background to skip a plan that nobody waits for anymore. */
    private volatile long latestPlan;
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
     * @param background    runs the reading of files and the working out of large plans
     * @param userInterface runs what changes the properties
     */
    public DesignViewModel(DesignReader reader, Executor background, Executor userInterface) {
        this(reader, background, userInterface, PlanChain::run);
    }

    DesignViewModel(DesignReader reader, Executor background, Executor userInterface,
                    Function<Document, Stitched> chain) {
        this.chain = chain;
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
        if (open == null) {
            return Optional.empty();
        }
        Stitched latest = behind ? attempt(document.get()) : null;
        StitchPlan current = latest == null ? plan.get() : latest.plan();
        if (current.equals(savedPlan)) {
            return Optional.empty();
        }
        boolean replaced = open.file().equals(replacedFile);
        if (!replaced && current.equals(open.plan())) {
            return Optional.empty();
        }
        boolean threads = isRecolored(document.get());
        boolean stitchesSaved = current.equals(savedWithoutThreads);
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
            recolor(origins.get(block), thread);
        }
    }

    /** Sews every block that now has the same thread as this one with another thread. */
    public void recolorThread(int block, ThreadColor thread) {
        if (block >= 0 && block < blockCount()) {
            recolor(Recolor.sameThread(plan.get(), block).stream()
                    .flatMap(same -> origins.get(same).stream())
                    .toList(), thread);
        }
    }

    /** Takes over a suggestion, unless the plan it was made for isn't shown any more. */
    public void applyMatch(ChartMatch match) {
        if (match.before() == plan.get() && !behind) {
            Document next = document.get();
            for (DesignObject object : next.objects()) {
                if (object instanceof ImportedDesign imported) {
                    Recolor layer = new Recolor(imported.threads()).swapped(imported.source(), match.swaps());
                    next = next.with(imported.withThreads(layer.threads()));
                }
            }
            change(next);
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
        if (checked == null || checked != plan.get() || behind || finding.fix().isEmpty()) {
            return false;
        }
        List<Correction> fixes = new ArrayList<>(document.get().fixes());
        fixes.add(finding.fix().get().change());
        return change(document.get().withFixes(fixes));
    }

    /** Takes back the last fix. The chosen threads stay. */
    public void undoFix() {
        List<Correction> fixes = document.get().fixes();
        if (!fixes.isEmpty()) {
            change(document.get().withFixes(fixes.subList(0, fixes.size() - 1)));
        }
    }

    /** The names of the applied fixes, the last one at the end. */
    public ReadOnlyObjectProperty<List<String>> fixedProperty() {
        return fixed.getReadOnlyProperty();
    }

    /** Goes back to the threads that the design was read with. Applied fixes stay. */
    public void resetColors() {
        Document next = document.get();
        for (DesignObject object : next.objects()) {
            if (object instanceof ImportedDesign imported) {
                next = next.with(imported.withThreads(Map.of()));
            }
        }
        change(next);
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
     * The plan to show and to save, or null before the first design is open. It is worked out from the document: the
     * design as read with the chosen threads and the applied fixes. It changes after {@link #designProperty()}.
     */
    public ReadOnlyObjectProperty<StitchPlan> planProperty() {
        return plan.getReadOnlyProperty();
    }

    /** What is open and what was changed. Empty before the first design is open. */
    public ReadOnlyObjectProperty<Document> documentProperty() {
        return document.getReadOnlyProperty();
    }

    /** True while the plan of the latest change is worked out. The plan that is shown is older then. */
    public ReadOnlyBooleanProperty workingProperty() {
        return working.getReadOnlyProperty();
    }

    /** Whether the shown plan is the one of the document. Only such a plan may be saved, sent or fixed. */
    public boolean planIsCurrent() {
        return !behind;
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

    /** Sews source blocks with another thread. One whose object is gone is passed over. */
    private void recolor(List<BlockRef> blocks, ThreadColor thread) {
        Map<ObjectId, List<Integer>> perObject = blocks.stream().collect(Collectors.groupingBy(BlockRef::object,
                Collectors.mapping(BlockRef::block, Collectors.toList())));
        Document next = document.get();
        for (DesignObject object : next.objects()) {
            if (object instanceof ImportedDesign imported && perObject.containsKey(imported.id())) {
                Recolor layer = new Recolor(imported.threads())
                        .with(imported.source(), perObject.get(imported.id()), thread);
                next = next.with(imported.withThreads(layer.threads()));
            }
        }
        change(next);
    }

    /**
     * Takes over another state of the document and works its plan out. A document that equals the one that is there
     * changes nothing in the plan. The highest number that was given out to an object is never lost.
     *
     * @return false when the change couldn't be worked out, so that the design is as it was
     */
    boolean change(Document next) {
        if (next.equals(document.get())) {
            document.set(document.get().backTo(next));
            return true;
        }
        // Back to the design as it was opened, which gives the very same plan.
        if (next.equals(asOpened)) {
            take(document.get().backTo(next));
            publish(asRead);
            return true;
        }
        if (isQuick(next)) {
            Stitched result = attempt(next);
            if (result == null) {
                // What is there stays, and the numbers of the failed change stay taken.
                document.set(next.backTo(document.get()));
                reportFault();
                return false;
            }
            take(document.get().backTo(next));
            publish(result);
            return true;
        }
        unshown.addLast(next);
        long request = take(document.get().backTo(next));
        working.set(true);
        workOut(next, request);
        return true;
    }

    /**
     * Takes the next document. From here on the shown plan is an older one, also for those who listen to the document.
     *
     * @return the number of the plan that it needs
     */
    private long take(Document next) {
        behind = true;
        long request = ++latestPlan;
        describe(next);
        return request;
    }

    private void workOut(Document next, long request) {
        background.execute(() -> {
            if (request != latestPlan) {
                return;
            }
            Stitched result = attempt(next);
            userInterface.execute(() -> {
                if (request != latestPlan) {
                    return;
                }
                if (result == null) {
                    takeBack();
                } else {
                    publish(result);
                }
            });
        });
    }

    private Stitched attempt(Document next) {
        try {
            return chain.apply(next);
        } catch (RuntimeException | Error e) {
            // Also running out of memory or stack must not leave the design half changed.
            System.getLogger(DesignViewModel.class.getName())
                    .log(System.Logger.Level.ERROR, "Working out the plan failed", e);
            return null;
        }
    }

    /** Only moving points around takes long: the threads are swapped a whole block at a time. */
    private static boolean isQuick(Document next) {
        boolean asRead = next.fixes().isEmpty()
                && next.objects().stream().allMatch(object -> object.transform().isIdentity());
        return asRead || next.objects().stream()
                .mapToInt(object -> switch (object) {
                    case ImportedDesign imported -> imported.source().stitchCount();
                })
                .sum() <= QUICK_STITCHES;
    }

    private void describe(Document next) {
        document.set(next);
        recolored.set(isRecolored(next));
        fixed.set(next.fixes().stream().map(Fix::label).toList());
    }

    /**
     * Takes back the last change, whose plan can't be worked out. The changes before it stay, and get their plan worked
     * out now.
     */
    private void takeBack() {
        unshown.pollLast();
        reportFault();
        Document previous = unshown.peekLast();
        if (previous == null) {
            latestPlan++;
            behind = false;
            describe(document.get().backTo(shownDocument));
            working.set(false);
        } else {
            workOut(previous, take(document.get().backTo(previous)));
        }
    }

    private void reportFault() {
        problem.set(new Problem("The change couldn't be made",
                "Stitchwren ran into a fault. The design is as it was before."));
    }

    private static boolean isRecolored(Document document) {
        return document.objects().stream()
                .anyMatch(object -> object instanceof ImportedDesign imported && !imported.threads().isEmpty());
    }

    /** Shows the plan of the document that is there now. Who listens to the plan finds it up to date. */
    private void publish(Stitched result) {
        unshown.clear();
        behind = false;
        shownDocument = document.get();
        origins = result.origins();
        showPlan(result.plan());
        working.set(false);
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
            case Result.Read(OpenDesign read, SourceFile source) -> {
                // Asked now, so that a file that can't be read asks nothing. Another file may be asked for meanwhile.
                if (!mayDiscard() || request != latestRequest) {
                    return;
                }
                savedPlan = null;
                savedWithoutThreads = null;
                replacedFile = null;
                selectedBlock.set(NO_BLOCK);
                asOpened = Document.EMPTY.add(source, read.plan());
                asRead = chain.apply(asOpened);
                latestPlan++;
                behind = true;
                describe(asOpened);
                design.set(new OpenDesign(asRead.plan(), read.name(), read.file(), read.warnings()));
                publish(asRead);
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
            DesignFiles.Loaded loaded = reader.load(file);
            DecodedDesign decoded = loaded.design();
            String format = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
            return new Result.Read(new OpenDesign(decoded.plan(), name, file, decoded.warnings()),
                    new SourceFile(name, format, FileBytes.of(loaded.bytes()), decoded.warnings()));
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
        record Read(OpenDesign design, SourceFile source) implements Result {
        }

        record Failed(Problem problem) implements Result {
        }
    }
}
