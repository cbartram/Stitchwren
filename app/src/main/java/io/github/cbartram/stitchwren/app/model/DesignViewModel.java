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
import io.github.cbartram.stitchwren.files.ProjectFiles;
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
import java.util.stream.IntStream;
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
    /** An order with fewer thread changes for at most this many parts and stitches is found at once. */
    static final int QUICK_ORDER_PARTS = 20;
    static final int QUICK_ORDER_STITCHES = 5_000;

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
    /** The part that was picked when the plan was last replaced, see {@link #pickedPart()}. */
    private BlockRef picked;
    /** The document that the shown plan was worked out from, the history at that time, and the plan itself. */
    private State shown = new State(Document.EMPTY, History.EMPTY);
    private Stitched shownResult = Stitched.EMPTY;
    /** The changes since then whose plan isn't there yet, the oldest first. */
    private final Deque<State> unshown = new ArrayDeque<>();
    /** The steps that lead to and from the document. */
    private History history = History.EMPTY;
    /** The gesture that still takes changes, or null. */
    private Gesture gesture;
    private final ReadOnlyObjectWrapper<String> undoName = new ReadOnlyObjectWrapper<>(this, "undoName");
    private final ReadOnlyObjectWrapper<String> redoName = new ReadOnlyObjectWrapper<>(this, "redoName");
    /** The document that was last saved as a whole, or null. */
    private Document savedDocument;
    private final ReadOnlyObjectWrapper<ProjectOnDisk> project = new ReadOnlyObjectWrapper<>(this, "project");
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
    private final ReadOnlyBooleanWrapper unsaved = new ReadOnlyBooleanWrapper(this, "unsaved");

    /**
     * The project file of the open design.
     *
     * @param digest of the bytes of the file when it was opened or last saved, see {@link ProjectFiles#digest}
     */
    public record ProjectOnDisk(Path file, String digest) {
    }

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
        mark();
    }

    /**
     * Takes note that this whole document was saved, so that it can be opened again as it is.
     *
     * @param saved the document, or null when no file is known to hold one anymore
     */
    public void markSaved(Document saved) {
        savedDocument = saved;
        mark();
    }

    /** Takes note of the file that the open design was saved to as a project. */
    public void savedAsProject(ProjectOnDisk file) {
        project.set(file);
        mark();
    }

    /** The project file of the open design, or null when it has none. */
    public ReadOnlyObjectProperty<ProjectOnDisk> projectProperty() {
        return project.getReadOnlyProperty();
    }

    /**
     * The changes that would be lost now.
     *
     * <p>A design with a project file loses nothing only when the file holds the document. A file for the machine
     * doesn't count there, because it can't put anything into the project.
     *
     * <p>Without a project file there are none when the plan is as it was last saved for the machine, or as the design
     * was read while the opened file still holds that. A save without threads counts for everything but changed threads.
     */
    public Optional<Unsaved> unsavedChanges() {
        OpenDesign open = design.get();
        if (open == null || document.get().equals(savedDocument)) {
            return Optional.empty();
        }
        ProjectOnDisk file = project.get();
        if (file != null) {
            return Optional.of(new Unsaved(String.valueOf(file.file().getFileName()), List.of(
                    "What you changed since the project was last saved. The project doesn't have these changes")));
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
        if (!stitchesSaved && !replaced && isReordered(document.get(), current)) {
            changes.add("Sewing with fewer thread changes");
        }
        if (!stitchesSaved && !replaced) {
            fixed.get().forEach(fix -> changes.add("The fix \"" + fix + "\""));
        }
        if (changes.isEmpty()) {
            changes.add("The changes that you made");
        }
        return Optional.of(new Unsaved(open.name(), List.copyOf(changes)));
    }

    /** Whether something would be lost, for a mark in the title. */
    public ReadOnlyBooleanProperty unsavedProperty() {
        return unsaved.getReadOnlyProperty();
    }

    /** Looks again whether something is unsaved. While a plan is worked out, only a project file can say it. */
    private void mark() {
        if (design.get() != null && (project.get() != null || !behind)) {
            unsaved.set(unsavedChanges().isPresent());
        }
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
        int next = block >= 0 && block < blockCount() ? block : NO_BLOCK;
        if (next != selectedBlock.get()) {
            picked = null;
        }
        selectedBlock.set(next);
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
            recolor("Change thread", origins.get(block), thread);
        }
    }

    /** Sews every block that now has the same thread as this one with another thread. */
    public void recolorThread(int block, ThreadColor thread) {
        if (block >= 0 && block < blockCount()) {
            List<Integer> same = Recolor.sameThread(plan.get(), block);
            recolor(same.size() == 1 ? "Change thread" : "Change threads",
                    same.stream().flatMap(each -> origins.get(each).stream()).toList(), thread);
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
            change("Match threads", next);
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
        return change(stepName(finding.fix().get().label()), document.get().withFixes(fixes));
    }

    /** Takes back the last step. Does nothing when there is none. */
    public void undo() {
        gesture = null;
        if (!history.undo().isEmpty()) {
            Document before = history.undo().getLast().document();
            show(document.get().backTo(before), history.undone(document.get()));
        }
    }

    /** Makes the last undone step again. Does nothing when there is none. */
    public void redo() {
        gesture = null;
        if (!history.redo().isEmpty()) {
            Document after = history.redo().getLast().document();
            show(document.get().backTo(after), history.redone(document.get()));
        }
    }

    /** The name of the step that {@link #undo()} takes back, or null when there is none. */
    public ReadOnlyObjectProperty<String> undoNameProperty() {
        return undoName.getReadOnlyProperty();
    }

    /** The name of the step that {@link #redo()} makes again, or null when there is none. */
    public ReadOnlyObjectProperty<String> redoNameProperty() {
        return redoName.getReadOnlyProperty();
    }

    /**
     * Begins one step that is made of many small changes, such as a drag. A gesture that was open is over.
     *
     * @param name what the step is called, such as "Move design"
     */
    public Gesture beginGesture(String name) {
        // A change that still waits for its plan is kept as it is, so that it is known when it is taken back.
        State last = unshown.peekLast();
        gesture = new Gesture(name, last == null ? new State(document.get(), history) : last);
        return gesture;
    }

    /**
     * Changes that count as one step. It is over after {@link #end()} or {@link #cancel()}, and also by itself at any
     * other change, at undo, redo, another gesture or another design. What it changed until then stays as one step, so
     * a gesture that is never ended does no harm. A gesture that is over does nothing.
     */
    public final class Gesture {
        private final String name;
        /** The state from before the gesture, or what is left of it when its change was taken back. */
        private State start;

        private Gesture(String name, State start) {
            this.name = name;
            this.start = start;
        }

        /**
         * Takes over the next state. Back at the state from before the gesture, there is no step.
         *
         * @return false when the gesture is over, or the change couldn't be worked out
         */
        public boolean change(Document next) {
            if (gesture != this) {
                return false;
            }
            return show(document.get().backTo(next), next.equals(start.document())
                    ? start.history()
                    : start.history().record(name, start.document(), next));
        }

        /** Keeps what was changed. */
        public void end() {
            if (gesture == this) {
                gesture = null;
            }
        }

        /** Goes back to the state from before the gesture, which leaves no step. */
        public void cancel() {
            if (gesture == this) {
                gesture = null;
                show(document.get().backTo(start.document()), start.history());
            }
        }
    }

    /** What the step of a fix is called. A fix is named as a command, so its name is quoted. */
    public static String stepName(String fix) {
        return "\"" + fix + "\"";
    }

    /** The names of the applied fixes, the last one at the end. */
    public ReadOnlyObjectProperty<List<String>> fixedProperty() {
        return fixed.getReadOnlyProperty();
    }

    /** Lets the parts be sewn in another order with fewer thread changes, or in the order of the design. */
    public void setFewerThreadChanges(boolean fewer) {
        change("Change sewing order", document.get().withFewerThreadChanges(fewer));
    }

    /** Goes back to the threads that the design was read with. Applied fixes stay. */
    public void resetColors() {
        Document next = document.get();
        for (DesignObject object : next.objects()) {
            if (object instanceof ImportedDesign imported) {
                next = next.with(imported.withThreads(Map.of()));
            }
        }
        change("Reset threads", next);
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
    private void recolor(String name, List<BlockRef> blocks, ThreadColor thread) {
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
        change(name, next);
    }

    /**
     * Takes over another state of the document as one step, and works its plan out. A document that equals the one that
     * is there is no step. The highest number that was given out to an object is never lost.
     *
     * @param name what the step is called in the menu
     * @return false when the change couldn't be worked out, so that the design is as it was
     */
    boolean change(String name, Document next) {
        gesture = null;
        Document current = document.get();
        return show(current.backTo(next), next.equals(current) ? history : history.record(name, current, next));
    }

    /**
     * Shows a document and the history that belongs to it. When its plan can't be worked out, both stay as they are.
     */
    private boolean show(Document next, History after) {
        if (next.equals(document.get())) {
            history = after;
            describe(next);
            return true;
        }
        Stitched result = null;
        if (next.equals(shown.document())) {
            result = shownResult;
        } else if (next.equals(asOpened)) {
            // The design as it was opened gives the very same plan.
            result = asRead;
        } else if (isQuick(next)) {
            result = attempt(next);
            if (result == null) {
                // What is there stays, and the numbers of the failed change stay taken.
                document.set(next.backTo(document.get()));
                reportFault();
                return false;
            }
        }
        history = after;
        long request = take(next);
        if (result != null) {
            publish(result);
        } else {
            unshown.addLast(new State(next, after));
            working.set(true);
            workOut(next, request);
        }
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

    /**
     * Only moving points around and comparing parts take long: the threads are swapped a whole block at a time.
     * Grouping and ordering take longer with every part, so only a small design is certain to be quick then.
     */
    private static boolean isQuick(Document next) {
        boolean asRead = next.fixes().isEmpty() && !next.fewerThreadChanges()
                && next.objects().stream().allMatch(object -> object.transform().isIdentity());
        if (asRead) {
            return true;
        }
        List<StitchPlan> sources = next.objects().stream()
                .map(object -> switch (object) {
                    case ImportedDesign imported -> imported.source();
                })
                .toList();
        int stitches = sources.stream().mapToInt(StitchPlan::stitchCount).sum();
        if (next.fewerThreadChanges()) {
            return stitches <= QUICK_ORDER_STITCHES
                    && sources.stream().mapToInt(source -> source.blocks().size()).sum() <= QUICK_ORDER_PARTS;
        }
        return stitches <= QUICK_STITCHES;
    }

    private void describe(Document next) {
        document.set(next);
        recolored.set(isRecolored(next));
        fixed.set(next.fixes().stream().map(Fix::label).toList());
        undoName.set(history.undo().isEmpty() ? null : history.undo().getLast().name());
        redoName.set(history.redo().isEmpty() ? null : history.redo().getLast().name());
        mark();
    }

    /**
     * Takes back the last change, whose plan can't be worked out. The changes before it stay, and get their plan worked
     * out now.
     */
    private void takeBack() {
        State failed = unshown.pollLast();
        reportFault();
        State previous = unshown.peekLast();
        if (gesture != null && gesture.start == failed) {
            gesture.start = previous == null ? shown : previous;
        }
        if (previous == null) {
            latestPlan++;
            behind = false;
            history = shown.history();
            describe(document.get().backTo(shown.document()));
            working.set(false);
        } else {
            history = previous.history();
            workOut(previous.document(), take(document.get().backTo(previous.document())));
        }
    }

    private void reportFault() {
        problem.set(new Problem("The change couldn't be made",
                "Stitchwren ran into a fault. The design is as it was before."));
    }

    /** Whether the order with fewer thread changes makes this plan another one. */
    private boolean isReordered(Document current, StitchPlan shown) {
        if (!current.fewerThreadChanges()) {
            return false;
        }
        Stitched first = attempt(current.withFewerThreadChanges(false));
        return first == null || !first.plan().equals(shown);
    }

    private static boolean isRecolored(Document document) {
        return document.objects().stream()
                .anyMatch(object -> object instanceof ImportedDesign imported && !imported.threads().isEmpty());
    }

    /**
     * Shows the plan of the document that is there now. Who listens to the plan finds it up to date. The selection stays
     * on the part that is made of the same source blocks, and nothing is selected when there is none.
     */
    private void publish(Stitched result) {
        unshown.clear();
        behind = false;
        boolean reorders = shown.document().fewerThreadChanges() || document.get().fewerThreadChanges();
        BlockRef part = pickedPart();
        shown = new State(document.get(), history);
        shownResult = result;
        int before = selectedBlock.get();
        int next = reorders ? movedSelection(part, result.origins())
                : before == NO_BLOCK ? NO_BLOCK : result.origins().indexOf(origins.get(before));
        origins = result.origins();
        // First where the plan that is there has that block too, so that nobody sees the selection jump.
        if (next < blockCount()) {
            selectedBlock.set(next);
        }
        showPlan(result.plan());
        selectedBlock.set(next);
        picked = next == NO_BLOCK ? null : part;
        working.set(false);
        mark();
    }

    /**
     * The part of the file that the selection stands for, or null when nothing is selected. A block that was joined
     * holds several, and the one that was picked before they were joined stays the one.
     */
    private BlockRef pickedPart() {
        int block = selectedBlock.get();
        if (block == NO_BLOCK || block >= origins.size()) {
            return null;
        }
        List<BlockRef> parts = origins.get(block);
        return picked != null && parts.contains(picked) ? picked : parts.getFirst();
    }

    /** Where the picked part is in a new order, so that it stays picked. */
    private int movedSelection(BlockRef part, List<List<BlockRef>> next) {
        if (part == null || next.equals(origins)) {
            return selectedBlock.get();
        }
        return IntStream.range(0, next.size())
                .filter(i -> next.get(i).contains(part))
                .findFirst()
                .orElse(NO_BLOCK);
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
                Document opened = Document.EMPTY.add(source, read.plan());
                takeOver(opened, chain.apply(opened), read, null);
            }
            case Result.Project(Document opened, Stitched stitched, ProjectOnDisk file) -> {
                if (!mayDiscard() || request != latestRequest) {
                    return;
                }
                ProjectOnDisk now = project.get();
                if (now != null && now.file().equals(file.file()) && !now.digest().equals(file.digest())) {
                    // The question saved over this file after it was read.
                    open(file.file());
                    return;
                }
                takeOver(opened, stitched, projectDesign(opened, stitched, file.file()), file);
            }
            case Result.Failed(Problem failure) -> problem.set(failure);
        }
    }

    /**
     * Makes this the open design, with no steps to undo.
     *
     * @param read     what was opened, whose plan becomes the one of the document
     * @param fromFile the project file that the document comes from, or null
     */
    private void takeOver(Document opened, Stitched stitched, OpenDesign read, ProjectOnDisk fromFile) {
        savedPlan = null;
        savedWithoutThreads = null;
        replacedFile = null;
        // A project holds the very document that is shown, so it counts as saved.
        markSaved(fromFile == null ? null : opened);
        history = History.EMPTY;
        gesture = null;
        selectedBlock.set(NO_BLOCK);
        asOpened = opened;
        asRead = stitched;
        latestPlan++;
        behind = true;
        describe(asOpened);
        project.set(fromFile);
        design.set(new OpenDesign(asRead.plan(), read.name(), read.file(), read.warnings()));
        publish(asRead);
    }

    private static OpenDesign projectDesign(Document opened, Stitched stitched, Path file) {
        List<String> warnings = opened.objects().stream()
                .flatMap(object -> switch (object) {
                    case ImportedDesign imported -> imported.file().warnings().stream();
                })
                .toList();
        return new OpenDesign(stitched.plan(), String.valueOf(file.getFileName()), file, warnings);
    }

    private Result readProject(Path file, String title) {
        try {
            byte[] content = ProjectFiles.load(file);
            Document opened = ProjectFiles.decode(content);
            Stitched stitched = attempt(opened);
            return stitched == null
                    ? failed(title, "Stitchwren can't work out the stitches of this project. It was left as it is.")
                    : new Result.Project(opened, stitched, new ProjectOnDisk(file, ProjectFiles.digest(content)));
        } catch (DesignFormatException e) {
            return failed(title, e.getMessage());
        } catch (NoSuchFileException e) {
            return failed(title, "The file isn't there. It may have been moved, renamed or deleted.");
        } catch (IOException e) {
            return failed(title, "The computer didn't allow reading it. Another program may be using it.");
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
                return failed(title, "This is a folder. Choose a single .pes, .dst or .stitchwren file.");
            }
            if (ProjectFiles.isProject(name)) {
                return readProject(file, title);
            }
            if (DesignCodecs.forFileName(name).isEmpty()) {
                return failed(title, "Stitchwren opens .pes, .dst and .stitchwren files only.");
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

    /** A document, and the steps that lead to and from it. */
    private record State(Document document, History history) {
    }

    private sealed interface Result {
        record Project(Document document, Stitched stitched, ProjectOnDisk file) implements Result {
        }

        record Read(OpenDesign design, SourceFile source) implements Result {
        }

        record Failed(Problem problem) implements Result {
        }
    }
}
