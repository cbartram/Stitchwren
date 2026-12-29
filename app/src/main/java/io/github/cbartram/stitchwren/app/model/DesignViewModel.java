// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.app.recolor.ChartMatch;
import io.github.cbartram.stitchwren.app.recolor.Recolor;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.arrange.Density;
import io.github.cbartram.stitchwren.engine.document.BlockRef;
import io.github.cbartram.stitchwren.engine.document.DesignObject;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.FileBytes;
import io.github.cbartram.stitchwren.engine.document.Finishing;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.SourceFile;
import io.github.cbartram.stitchwren.engine.document.Stitched;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.rules.StartingValues;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Severity;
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
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;

/**
 * The open layout, the picked designs and the selected block. The layout is everything in the hoop: the designs and
 * their order. What a person changes is kept in a {@link Document}, and the plan is worked out from it. Every method is
 * called on the user interface thread, and every property changes on it.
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

    private static final String COMBINED = " combined";
    private static final String TOO_MANY = "a layout holds at most " + Document.MOST_OBJECTS + " designs.";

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
    /** What a save that still runs puts into the project file, or null. */
    private Document writingDocument;
    /** What a save for the machine that still runs writes, or null. */
    private StitchPlan writingPlan;
    /** The real place of each file that was looked at in the background, so that comparing needs no drive. */
    private final Map<Path, Path> realPlaces = new ConcurrentHashMap<>();
    /** The plan that was last saved with its threads, or null when this design wasn't saved like that. */
    private StitchPlan savedPlan;
    /** The plan that was last saved to a file without threads, or null. */
    private StitchPlan savedWithoutThreads;
    /** The files that hold those two, or null when not known. */
    private Path savedPlanFile;
    private Path savedWithoutThreadsFile;
    /** The opened file once a save replaced it, or null. It then doesn't hold the design as read anymore. */
    private Path replacedFile;
    private Predicate<Unsaved> discard = _ -> true;
    private boolean asking;
    private final ReadOnlyObjectWrapper<Set<ObjectId>> pickedDesigns =
            new ReadOnlyObjectWrapper<>(this, "pickedDesigns", Set.of());
    private final ReadOnlyStringWrapper name = new ReadOnlyStringWrapper(this, "name", "");
    private final ReadOnlyStringWrapper baseName = new ReadOnlyStringWrapper(this, "baseName", "");
    private final ReadOnlyObjectWrapper<List<String>> warnings =
            new ReadOnlyObjectWrapper<>(this, "warnings", List.of());
    /** Whether what was opened is a project. */
    private boolean fromProject;
    /** The files of the designs that were added. */
    private final Set<Path> addedFiles = new LinkedHashSet<>();
    /** How often a file that was asked for has replaced the layout. */
    private long opens;
    private boolean openPending;
    /** The files that were asked to be added and aren't yet, in the order in which they were asked for. */
    private final Deque<Adding> adding = new ArrayDeque<>();
    /** The request of the file that is shown, and of all that were shown. */
    private long shownRequest;
    private final Set<Long> everShown = new HashSet<>();
    /** An opened file that was read while a question was open, or null. */
    private Runnable waitingOpen;
    /** The files that were written, the oldest first. */
    private final List<Path> writes = new ArrayList<>();
    /** How many files had been written when the file that is being opened was handed over to be read. */
    private int writesBeforeRead;
    /** The document that may be lost for the file that is being opened, or null before that was answered. */
    private Document givenUp;
    /** Whether the answer was that the app closes. Nothing is shown from then on. */
    private boolean closed;
    /** How many plans are being worked out right now. */
    private final AtomicInteger running = new AtomicInteger();
    /** The latest plan that was asked for in the background, and the number of the last one that was handed there. */
    private Calculation wanted;
    private long handedOver;
    private final ReadOnlyBooleanWrapper unsaved = new ReadOnlyBooleanWrapper(this, "unsaved");
    /** The transforms that keep the designs where they are shown, see {@link #keepPlaces}. */
    private Supplier<Map<ObjectId, Transform>> places = Map::of;
    private final ReadOnlyIntegerWrapper added = new ReadOnlyIntegerWrapper(this, "added");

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
     * @param design  the name of the layout, see {@link #name()}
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
        givenUp = null;
        problem.set(null);
        readToOpen(request, file);
    }

    private void readToOpen(long request, Path file) {
        writesBeforeRead = writes.size();
        openPending = true;
        showLoading();
        background.execute(() -> {
            Result result = read(file, "opened");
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

    /** Adds design files to the open layout, each at the place where its file puts it. */
    public void add(List<Path> files) {
        add(files, Placement.AS_IN_FILE);
    }

    /**
     * Reads design files in the background and adds them to the open layout, sewn after the others, as one step. They
     * are picked then. The project file stays. When one of them can't be read, nothing is added and
     * {@link #problemProperty()} says why. A project can't be added. While nothing is open, the first file is opened
     * and the others are added to it.
     *
     * <p>Designs that are asked for while a file is being opened are added to that one. They aren't added when it
     * doesn't open, or when another one was opened before they were read, and {@link #problemProperty()} says so.
     * While a question about unsaved changes is open, they wait for the answer.
     */
    public void add(List<Path> files, Placement placement) {
        if (files.isEmpty()) {
            return;
        }
        List<Path> asked = List.copyOf(files);
        if (asked.size() > Document.MOST_OBJECTS) {
            problem.set(null);
            tellNotAdded(asked, TOO_MANY);
            return;
        }
        // The open that this follows, or else the layout that is there.
        boolean follows = openPending;
        long request = latestRequest;
        long opened = opens;
        problem.set(null);
        Adding slot = new Adding();
        adding.add(slot);
        showLoading();
        background.execute(() -> {
            List<Result.Read> read = new ArrayList<>();
            Problem failure = null;
            for (Path file : asked) {
                switch (read(file, "added")) {
                    case Result.Read one -> read.add(one);
                    case Result.Failed(Problem why) -> failure = why;
                    case Result.Project _ -> throw new IllegalStateException("A project can't be added");
                }
                if (failure != null) {
                    break;
                }
            }
            Problem why = failure;
            Added answer = new Added(asked, follows, request, opened, read, why, placement);
            userInterface.execute(() -> {
                slot.answer = answer;
                addAnswered();
            });
        });
    }

    /**
     * While a fix has fitted the plan into the field, adding, copying or taking out a design takes that fix back. These
     * transforms then go into the same step, so that the other designs stay where they are shown.
     *
     * @param shown gives those transforms, and none while no such fix is applied
     */
    public void keepPlaces(Supplier<Map<ObjectId, Transform>> shown) {
        places = shown;
    }

    private Document asShown() {
        Document now = document.get();
        Map<ObjectId, Transform> shownAt = new HashMap<>(places.get());
        shownAt.keySet().removeIf(id -> now.object(id).isEmpty());
        return shownAt.isEmpty() ? now : now.withTransforms(shownAt);
    }

    /** Takes designs out of the layout, as one step. */
    public void takeOut(Collection<ObjectId> designs) {
        if (present(designs, document.get()).isEmpty()) {
            return;
        }
        Document next = asShown();
        for (ObjectId id : designs) {
            next = next.without(id);
        }
        int gone = document.get().objects().size() - next.objects().size();
        change(gone == 1 ? "Take out design" : "Take out designs", next);
    }

    /** Adds designs of the layout a second time, at the same place, and picks the copies. */
    public void copy(Collection<ObjectId> designs) {
        copy(designs, UnaryOperator.identity());
    }

    /**
     * Adds designs of the layout a second time, sewn after the others, as one step, and picks the copies.
     *
     * @param place gives the transform of a copy from the one of its design
     */
    public void copy(Collection<ObjectId> designs, UnaryOperator<Transform> place) {
        Document next = document.get();
        List<DesignObject> wanted = next.objects().stream().filter(object -> designs.contains(object.id())).toList();
        Optional<String> why = tooMuch(Stream.concat(next.objects().stream(), wanted.stream())
                .map(DesignViewModel::stitchesOf)
                .toList());
        if (why.isPresent()) {
            problem.set(new Problem("Nothing was copied", "Nothing was copied, because " + why.get()));
            return;
        }
        List<ObjectId> copies = new ArrayList<>();
        Document before = asShown();
        if (!wanted.isEmpty()) {
            next = before;
        }
        for (DesignObject object : before.objects()) {
            if (designs.contains(object.id())) {
                next = next.copy(object.id());
                ObjectId copy = new ObjectId(next.lastId());
                next = next.withTransforms(Map.of(copy, place.apply(object.transform())));
                copies.add(copy);
            }
        }
        if (!copies.isEmpty() && change(copies.size() == 1 ? "Copy design" : "Copy designs", next)) {
            pickDesigns(copies);
            added.set(added.get() + 1);
        }
    }

    /**
     * Sews a design at another place in the order, counted from 0. Parts of the same thread that were joined by a fix
     * are apart again. While {@link Document#fewerThreadChanges()} is on, the parts may be sewn in yet another order.
     */
    public void moveInOrder(ObjectId design, int place) {
        change("Change order of designs", document.get().moved(design, place));
    }

    /** Sews the designs in this order, as one step. Designs that aren't named keep their places behind them. */
    public void reorder(List<ObjectId> order) {
        Document next = document.get();
        for (int place = 0; place < order.size(); place++) {
            next = next.moved(order.get(place), place);
        }
        change("Change order of designs", next);
    }

    /** How often designs were added, from files or as copies. */
    public ReadOnlyIntegerProperty addedProperty() {
        return added.getReadOnlyProperty();
    }

    /**
     * What a check of the layout lists beside the findings of the plan: the warnings of the reader, and each design
     * that was scaled so far that its stitches lie much closer or further apart.
     */
    List<Finding> layoutFindings(MachineProfile machine) {
        List<Finding> found = new ArrayList<>(warningFindings());
        openEnds(machine).ifPresent(found::add);
        List<DesignObject> designs = shownDocument().objects();
        for (DesignObject object : designs) {
            double scale = object.transform().scale();
            if (ScaleText.level(scale) != Density.Level.FINE) {
                String who = designs.size() > 1 ? nameOf(object.id()) : "The design";
                found.add(new Finding(Severity.WARNING, "DENSITY", who + " is " + ScaleText.of(scale)));
            }
        }
        return found;
    }

    /** Says that the thread can come undone where the machine had no room for a lock. It doesn't stop a save. */
    private Optional<Finding> openEnds(MachineProfile machine) {
        int open = shownResult.finishing().open();
        if (open == 0) {
            return Optional.empty();
        }
        String ends = open == 1 ? "1 thread end has no lock" : String.format(Locale.ROOT,
                "%,d thread ends have no lock", open);
        return Optional.of(new Finding(Severity.WARNING, "OPEN_ENDS", String.format(Locale.ROOT,
                "%s, because the %s takes at most %,d stitches. The thread can come undone there. Use a design with "
                        + "fewer stitches, or put a drop of glue or a knot on the thread behind the fabric.",
                ends, machine.name(), machine.maxStitches())));
    }

    /** The designs of the shown layout, for what the check says about them. */
    List<LayoutFindings.Design> layoutDesigns() {
        return shownDocument().objects().stream().map(object -> switch (object) {
            case ImportedDesign design ->
                    new LayoutFindings.Design(nameOf(design.id()), design.source(), design.transform());
        }).toList();
    }

    /**
     * Moves, turns, mirrors or resizes designs as one step.
     *
     * @param name what the step is called, such as "Align designs"
     * @return false when the change couldn't be worked out
     */
    public boolean transform(String name, Map<ObjectId, Transform> transforms) {
        return change(name, document.get().withTransforms(transforms));
    }

    /** The designs that are picked. */
    public ReadOnlyObjectProperty<Set<ObjectId>> pickedDesignsProperty() {
        return pickedDesigns.getReadOnlyProperty();
    }

    /** Picks these designs and no others. A selected part that belongs to none of them is let go. */
    public void pickDesigns(Collection<ObjectId> designs) {
        Set<ObjectId> next = present(designs, document.get());
        letGoUnpicked(next);
        setPicked(next);
    }

    /** Picks a design too, or lets it go when it is picked. */
    public void togglePicked(ObjectId design) {
        Set<ObjectId> next = new LinkedHashSet<>(pickedDesigns.get());
        if (!next.remove(design)) {
            next.add(design);
        }
        pickDesigns(next);
    }

    /**
     * The designs that a part of the shown plan comes from, the one that is sewn first at the front. A part that was
     * joined can have several. Empty for a number without a part.
     */
    public List<ObjectId> designsOf(int block) {
        return block >= 0 && block < origins.size()
                ? origins.get(block).stream().map(BlockRef::object).distinct().toList()
                : List.of();
    }

    /**
     * The document that the shown plan was worked out from. It is older than {@link #documentProperty()} while
     * {@link #planIsCurrent()} is false.
     */
    public Document shownDocument() {
        return shown.document();
    }

    /**
     * The name of the layout: the file of its design, or for several designs the first of them and how many more there
     * are. A project gives it its own name then. Empty while nothing is open.
     */
    public String name() {
        OpenDesign open = design.get();
        if (open == null) {
            return "";
        }
        List<DesignObject> designs = document.get().objects();
        if (designs.size() > 1) {
            ProjectOnDisk file = project.get();
            return file != null ? String.valueOf(file.file().getFileName())
                    : fileName(designs.getFirst()) + " and " + (designs.size() - 1) + " more";
        }
        return fromProject || designs.isEmpty() ? open.name() : fileName(designs.getFirst());
    }

    public ReadOnlyStringProperty nameProperty() {
        return name.getReadOnlyProperty();
    }

    /**
     * The name to suggest for a file of the layout, without an extension. For several designs it isn't the name of one
     * of their files, so that saving doesn't lead onto an original.
     */
    public String baseName() {
        return baseName(UnaryOperator.identity());
    }

    /**
     * {@link #baseName()} with the name of the first of several designs made safe first. It is cut before the word for
     * several designs is added, so that the result never is the name of the original.
     */
    String baseName(UnaryOperator<String> safe) {
        OpenDesign open = design.get();
        if (open == null) {
            return "";
        }
        List<DesignObject> designs = document.get().objects();
        if (designs.size() > 1) {
            ProjectOnDisk file = project.get();
            return file != null ? DesignFiles.baseName(file.file())
                    : cut(safe.apply(withoutExtension(fileName(designs.getFirst()))),
                            StartingValues.LONGEST_NAME - COMBINED.length()) + COMBINED;
        }
        return fromProject || designs.isEmpty()
                ? DesignFiles.baseName(open.file())
                : withoutExtension(fileName(designs.getFirst()));
    }

    public ReadOnlyStringProperty baseNameProperty() {
        return baseName.getReadOnlyProperty();
    }

    /** The file name of a design, with a number from the second design with the same name on. */
    public String nameOf(ObjectId design) {
        Map<String, Integer> seen = new HashMap<>();
        for (DesignObject object : document.get().objects()) {
            String file = fileName(object);
            int number = seen.merge(file, 1, Integer::sum);
            if (object.id().equals(design)) {
                return number == 1 ? file : file + " (" + number + ")";
            }
        }
        return "";
    }

    /** What the reader lost or guessed. With several designs, each line starts with the file that it is about. */
    public ReadOnlyObjectProperty<List<String>> warningsProperty() {
        return warnings.getReadOnlyProperty();
    }

    /** The warnings of the reader, listed among what a check found. */
    List<Finding> warningFindings() {
        return warnings.get().stream().map(warning -> new Finding(Severity.WARNING, "READ", warning)).toList();
    }

    /** The file that was opened, unless it is a project. */
    Optional<Path> openedFile() {
        return fromProject ? Optional.empty() : design().map(OpenDesign::file);
    }

    /** The files that were added. They stay listed when their designs are taken out, because they are originals. */
    List<Path> addedFiles() {
        return List.copyOf(addedFiles);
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
        saved(written, withThreads, replaced, null);
    }

    /** As {@link #saved(StitchPlan, boolean, Path)}, with the file that now holds the plan. */
    void saved(StitchPlan written, boolean withThreads, Path replaced, Path file) {
        if (replaced != null) {
            replacedFile = replaced;
        }
        if (withThreads) {
            savedPlan = written;
            savedPlanFile = file;
        } else {
            savedWithoutThreads = written;
            savedWithoutThreadsFile = file;
        }
        mark();
    }

    /** Takes note that a file may not hold what was saved to it anymore. */
    void forgetSaved(Path file) {
        if (savedPlanFile != null && samePlace(savedPlanFile, file)) {
            savedPlan = null;
        }
        if (savedWithoutThreadsFile != null && samePlace(savedWithoutThreadsFile, file)) {
            savedWithoutThreads = null;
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

    /**
     * Takes note of what a running save puts into a project file. Until it ends, only that counts as saved.
     *
     * @param written the document, or null when the save ended
     */
    void writing(Document written) {
        writingDocument = written;
        mark();
    }

    /** As {@link #writing(Document)}, for a save for the machine. */
    void writingForMachine(StitchPlan written) {
        writingPlan = written;
        mark();
    }

    /** Looks up where a file really is. It reads the drive, so it is called in the background. */
    void learn(Path file) {
        try {
            realPlaces.put(file, file.toRealPath());
        } catch (IOException e) {
            System.getLogger(DesignViewModel.class.getName())
                    .log(System.Logger.Level.DEBUG, "Couldn't look up " + file, e);
        }
    }

    /** Takes note of the file that the open design was saved to as a project. */
    public void savedAsProject(ProjectOnDisk file) {
        project.set(file);
        describeLayout();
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
     * <p>Without a project file a layout of several designs is always unsaved, because a file for the machine can't
     * bring back designs that can be moved one by one. With one design there are no changes when the plan is as it was
     * last saved for the machine, or as the design was read while the opened file still holds that. A save without
     * threads counts for everything but changed threads.
     */
    public Optional<Unsaved> unsavedChanges() {
        OpenDesign open = design.get();
        boolean held = document.get().equals(savedDocument);
        boolean beingReplaced = writingDocument != null && !writingDocument.equals(document.get());
        if (open == null || held && !beingReplaced) {
            return Optional.empty();
        }
        ProjectOnDisk file = project.get();
        if (file != null) {
            return Optional.of(new Unsaved(String.valueOf(file.file().getFileName()), List.of(held
                    ? "What is on screen now. A save that still runs puts something else into the project"
                    : "What you changed since the project was last saved. The project doesn't have these changes")));
        }
        boolean several = document.get().objects().size() > 1;
        if (several) {
            return Optional.of(new Unsaved(name(), severalChanges()));
        }
        Stitched latest = behind ? attempt(document.get()) : null;
        StitchPlan current = latest == null ? plan.get() : latest.plan();
        if (writingPlan != null && !writingPlan.equals(current)) {
            return Optional.of(new Unsaved(name(), List.of(
                    "What is on screen now. A save that still runs writes something else")));
        }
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
        if (!stitchesSaved && !replaced && (latest == null ? shownResult : latest).reordered()) {
            changes.add("Sewing with fewer thread changes");
        }
        if (!stitchesSaved && !replaced) {
            describeArrangement(changes);
            fixed.get().forEach(fix -> changes.add("The fix \"" + fix + "\""));
        }
        if (changes.isEmpty()) {
            changes.add("The changes that you made");
        }
        return Optional.of(new Unsaved(name(), List.copyOf(changes)));
    }

    /** What would be lost with a layout of several designs that has no project file. */
    private List<String> severalChanges() {
        List<String> changes = new ArrayList<>();
        if (isRecolored(document.get())) {
            changes.add("The threads that you changed");
        }
        if (isReordered()) {
            changes.add("Sewing with fewer thread changes");
        }
        describeArrangement(changes);
        fixed.get().forEach(fix -> changes.add("The fix \"" + fix + "\""));
        changes.add("The arrangement of your designs. A file for the machine holds the stitches, but only a project "
                + "keeps the designs apart");
        return List.copyOf(changes);
    }

    /** One line for each way in which the designs differ from the ones that were opened. */
    private void describeArrangement(List<String> changes) {
        List<DesignObject> before = asOpened.objects();
        List<DesignObject> now = document.get().objects();
        List<ObjectId> first = before.stream().map(DesignObject::id).toList();
        List<ObjectId> last = now.stream().map(DesignObject::id).toList();
        if (!first.containsAll(last)) {
            changes.add("The designs that you added");
        }
        if (!last.containsAll(first)) {
            changes.add("The designs that you took out");
        }
        if (!first.stream().filter(last::contains).toList().equals(last.stream().filter(first::contains).toList())) {
            changes.add("The new order of the designs");
        }
        if (now.stream().anyMatch(object -> asOpened.object(object.id())
                .filter(old -> !old.transform().equals(object.transform()))
                .isPresent())) {
            changes.add("What you moved, turned, mirrored or resized");
        }
    }

    /** Whether something would be lost, for a mark in the title. */
    public ReadOnlyBooleanProperty unsavedProperty() {
        return unsaved.getReadOnlyProperty();
    }

    /**
     * Looks again whether something is unsaved. While a plan is worked out, only a project file can say it, or the
     * number of designs.
     */
    private void mark() {
        if (design.get() == null) {
            return;
        }
        if (project.get() != null || !behind) {
            unsaved.set(unsavedChanges().isPresent());
        } else if (document.get().objects().size() > 1) {
            unsaved.set(true);
        }
    }

    /**
     * Whether the app may close. Asks when changes would be lost. While that question is open, the answer to another
     * one is no. A yes is the decision to close: files that are still being read are given up with the rest, and
     * nothing is shown anymore. After a no, what had to wait for the answer goes on.
     */
    public boolean mayDiscard() {
        boolean may = ask();
        if (may) {
            closed = true;
            waitingOpen = null;
            adding.clear();
        } else {
            resume();
        }
        return may;
    }

    /** {@link #mayDiscard()} without deciding anything about what waits for the answer. */
    private boolean ask() {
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

    /**
     * Selects a block, counted from 0 in sewing order, and picks its design. A number without a block selects nothing,
     * and the picked designs stay.
     */
    public void select(int block) {
        int next = block >= 0 && block < blockCount() ? block : NO_BLOCK;
        Set<ObjectId> designs = next == NO_BLOCK ? Set.of() : present(designsOf(next), document.get());
        // A part whose designs are all taken out, and whose plan is still shown, can't be selected.
        if (designs.isEmpty()) {
            next = NO_BLOCK;
        }
        if (next != selectedBlock.get()) {
            picked = null;
        }
        if (next != NO_BLOCK) {
            setPicked(designs);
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
        String name = LayoutFindings.fixName(finding.fix().get().change(), document.get().objects().size());
        return change(stepName(name), document.get().withFixes(fixes));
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
        gesture = last == null
                ? new Gesture(name, new State(document.get(), history), shownResult)
                : new Gesture(name, last, null);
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
        /** The plan from before the gesture, or null when it wasn't there yet. */
        private final Stitched plan;

        private Gesture(String name, State start, Stitched plan) {
            this.name = name;
            this.start = start;
            this.plan = plan;
        }

        /**
         * Moves, turns, mirrors or resizes designs, counted from the state before the gesture. A design that isn't
         * named is as it was then.
         *
         * @return as {@link #change}
         */
        public boolean transform(Map<ObjectId, Transform> transforms) {
            return change(start.document().withTransforms(transforms));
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
            boolean back = next.equals(start.document());
            return show(document.get().backTo(next),
                    back ? start.history() : start.history().record(name, start.document(), next),
                    back ? plan : null);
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
                show(document.get().backTo(start.document()), start.history(), plan);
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

    /**
     * The design or project as it was opened, or null before the first one is open. Adding and taking out designs
     * doesn't change it, see {@link #name()} for what is open now.
     */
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

    /** What the finishing added to the shown plan. */
    Finishing finishing() {
        return shownResult.finishing();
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

    private boolean show(Document next, History after) {
        return show(next, after, null);
    }

    /**
     * Shows a document and the history that belongs to it. When its plan can't be worked out, both stay as they are.
     *
     * @param known the plan of the document when it is at hand, or null
     */
    private boolean show(Document next, History after, Stitched known) {
        if (next.equals(document.get())) {
            history = after;
            describe(next);
            return true;
        }
        Stitched result = known;
        if (result != null) {
            // It is at hand.
        } else if (next.equals(shown.document())) {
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

    /**
     * Works a plan out in the background. While one is being worked out, no other one starts, and after it only the
     * newest one that was asked for, so that many changes in a row, as of a drag, don't pile up work.
     */
    private void workOut(Document next, long request) {
        wanted = new Calculation(next, request);
        if (running.get() == 0) {
            handOver();
        }
    }

    private void handOver() {
        Calculation asked = wanted;
        handedOver = asked.request();
        background.execute(() -> {
            if (asked.request() != latestPlan) {
                return;
            }
            running.incrementAndGet();
            Stitched result = attempt(asked.document());
            userInterface.execute(() -> {
                running.decrementAndGet();
                if (asked.request() != latestPlan) {
                    if (wanted.request() == latestPlan && handedOver != latestPlan) {
                        handOver();
                    }
                } else if (result == null) {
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
        // While a fix has fitted the plan into the field, adding or taking out a design has to know where each one is
        // shown, see keepPlaces. So that plan is never waited for.
        if (next.fixes().stream().anyMatch(Correction.FitInField.class::isInstance)) {
            return true;
        }
        boolean asRead = next.fixes().isEmpty() && !next.fewerThreadChanges()
                && next.objects().stream().allMatch(object -> object.transform().isIdentity());
        // Several designs get locks and trims, which means going through every stitch.
        if (asRead && next.objects().size() < 2) {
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
        fixed.set(next.fixes().stream()
                .map(fix -> LayoutFindings.fixName(fix, next.objects().size()))
                .toList());
        undoName.set(history.undo().isEmpty() ? null : history.undo().getLast().name());
        redoName.set(history.redo().isEmpty() ? null : history.redo().getLast().name());
        Set<ObjectId> still = present(pickedDesigns.get(), next);
        letGoUnpicked(still);
        setPicked(still);
        describeLayout();
        mark();
    }

    /** Brings the names and the warnings of the layout up to date. */
    private void describeLayout() {
        name.set(name());
        baseName.set(baseName());
        List<DesignObject> designs = document.get().objects();
        // Copies share their file, which is named once.
        Set<SourceFile> told = new HashSet<>();
        List<String> found = designs.stream()
                .flatMap(object -> switch (object) {
                    case ImportedDesign imported -> {
                        if (!told.add(imported.file())) {
                            yield Stream.<String>empty();
                        }
                        String about = designs.size() == 1 ? "" : nameOf(imported.id()) + ": ";
                        yield imported.file().warnings().stream().map(warning -> about + warning);
                    }
                })
                .toList();
        if (!found.equals(warnings.get())) {
            warnings.set(found);
        }
    }

    /** A selected part always has one of its designs picked, so it goes when none of these is one of them. */
    private void letGoUnpicked(Set<ObjectId> designs) {
        int block = selectedBlock.get();
        if (block != NO_BLOCK && Collections.disjoint(designsOf(block), designs)) {
            picked = null;
            selectedBlock.set(NO_BLOCK);
        }
    }

    private void setPicked(Set<ObjectId> next) {
        if (!next.equals(pickedDesigns.get())) {
            pickedDesigns.set(Collections.unmodifiableSet(next));
        }
    }

    /** Those of these designs that the document holds, in its order. */
    private static Set<ObjectId> present(Collection<ObjectId> designs, Document in) {
        return in.objects().stream()
                .map(DesignObject::id)
                .filter(designs::contains)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static String fileName(DesignObject object) {
        return switch (object) {
            case ImportedDesign imported -> imported.file().name();
        };
    }

    private static String withoutExtension(String file) {
        int dot = file.lastIndexOf('.');
        return dot > 0 ? file.substring(0, dot) : file;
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
                "Stitchwren ran into a fault. The layout is as it was before."));
    }

    /**
     * Whether the order with fewer thread changes makes the plan another one. Only the order counts here, so a plan that
     * isn't there yet is worked out without the finishing.
     */
    private boolean isReordered() {
        Document current = document.get();
        if (!current.fewerThreadChanges()) {
            return false;
        }
        if (!behind) {
            return shownResult.reordered();
        }
        try {
            return PlanChain.runWithoutFinishing(current).reordered();
        } catch (RuntimeException | Error e) {
            System.getLogger(DesignViewModel.class.getName())
                    .log(System.Logger.Level.ERROR, "Working out the order of sewing failed", e);
            return true;
        }
    }

    private static boolean isRecolored(Document document) {
        return document.objects().stream()
                .anyMatch(object -> object instanceof ImportedDesign imported && !imported.threads().isEmpty());
    }

    /**
     * Shows the plan of the document that is there now. Who listens to the plan finds it up to date. The selection stays
     * on the part that is made of the same source blocks. Nothing is selected when there is none, or when none of its
     * designs is picked, because picking is never done here.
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
        if (next != NO_BLOCK && result.origins().get(next).stream()
                .noneMatch(each -> pickedDesigns.get().contains(each.object()))) {
            next = NO_BLOCK;
        }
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
        if (closed || request != latestRequest) {
            return;
        }
        // The question that is open is about the layout as it is. This gets its own after it.
        if (asking) {
            waitingOpen = () -> finish(request, result);
            return;
        }
        openPending = false;
        takeResult(request, result);
        resume();
    }

    /** Goes on with what had to wait. */
    private void resume() {
        Runnable open = waitingOpen;
        waitingOpen = null;
        if (open != null) {
            open.run();
        }
        addAnswered();
    }

    /**
     * Whether the file that was read may replace the layout now. A file that was written since, or after whose reading
     * a question was answered, is read again, so that what is shown is what it holds.
     */
    private boolean mayShow(long request, Path file) {
        if (writes.subList(writesBeforeRead, writes.size()).stream().anyMatch(written -> samePlace(written, file))) {
            readToOpen(request, file);
            return false;
        }
        if (!document.get().equals(givenUp) && unsavedChanges().isPresent()) {
            if (ask() && request == latestRequest) {
                givenUp = document.get();
                readToOpen(request, file);
            }
            return false;
        }
        return true;
    }

    /** Takes note that a file was written. What was read from it before isn't what it holds anymore. */
    void wrote(Path file) {
        writes.add(file);
        openedFile().filter(opened -> samePlace(opened, file)).ifPresent(opened -> replacedFile = opened);
        mark();
    }

    /** Takes note that another layout was saved over a project file, also when that project is the one shown. */
    void projectOverwritten(Path file) {
        wrote(file);
        ProjectOnDisk now = project.get();
        if (now != null && samePlace(now.file(), file)) {
            markSaved(null);
        }
    }

    /** Whether two names stand for one file, as far as was looked up. Capital letters don't tell files apart. */
    private boolean samePlace(Path one, Path other) {
        return place(one).equalsIgnoreCase(place(other));
    }

    private String place(Path file) {
        Path known = realPlaces.get(file);
        return (known != null ? known : file.toAbsolutePath().normalize()).toString();
    }

    private void takeResult(long request, Result result) {
        switch (result) {
            case Result.Read(OpenDesign read, SourceFile source) -> {
                // Asked now, so that a file that can't be read asks nothing.
                if (!mayShow(request, read.file())) {
                    return;
                }
                Document opened = Document.EMPTY.add(source, read.plan());
                opens++;
                shownAs(request);
                takeOver(opened, chain.apply(opened), read, null);
            }
            case Result.Project(Document opened, Stitched stitched, ProjectOnDisk file) -> {
                if (!mayShow(request, file.file())) {
                    return;
                }
                opens++;
                shownAs(request);
                takeOver(opened, stitched, projectDesign(opened, stitched, file.file()), file);
            }
            case Result.Failed(Problem failure) -> tell(failure);
        }
    }

    private void shownAs(long request) {
        shownRequest = request;
        everShown.add(request);
    }

    private void showLoading() {
        loading.set(openPending || !adding.isEmpty());
    }

    /** Says what went wrong, after what was already said and not yet read. */
    private void tell(Problem next) {
        Problem said = problem.get();
        problem.set(said == null ? next : new Problem(said.title(), said.detail() + " " + next.detail()));
    }

    private void tellNotAdded(List<Path> files, String why) {
        String names = files.getFirst().getFileName()
                + (files.size() == 1 ? "" : " and " + (files.size() - 1) + " more");
        String not = names + (files.size() == 1 ? " wasn't added" : " weren't added");
        tell(new Problem(not, not + ", because " + why));
    }

    /**
     * Adds what was read, in the order in which it was asked for. It waits while a question is open, because that is
     * about the layout as it is, and while the file that it was asked for after is being opened.
     */
    private void addAnswered() {
        while (!closed && !asking && !adding.isEmpty()) {
            Added next = adding.peek().answer;
            if (next == null || next.follows() && openPending && next.request() == latestRequest) {
                break;
            }
            adding.remove();
            finishAdd(next);
        }
        showLoading();
    }

    private void finishAdd(Added add) {
        if (add.follows() && !everShown.contains(add.request())) {
            tellNotAdded(add.files(), "the design or project that it was to be added to didn't open.");
            return;
        }
        if (add.follows() ? shownRequest != add.request() : add.opened() != opens) {
            tellNotAdded(add.files(), "another design or project was opened before it was read.");
            return;
        }
        if (add.failure() != null) {
            tell(add.failure());
            return;
        }
        List<Result.Read> read = add.read();
        Optional<String> why = tooMuch(Stream.concat(
                document.get().objects().stream().map(DesignViewModel::stitchesOf),
                read.stream().map(one -> one.design().plan().stitchCount())).toList());
        if (why.isPresent()) {
            tellNotAdded(add.files(), why.get());
            return;
        }
        List<Result.Read> left = read;
        if (design.get() == null) {
            Result.Read first = read.getFirst();
            Document alone = Document.EMPTY.add(first.source(), first.design().plan());
            takeOver(alone, chain.apply(alone), first.design(), null);
            left = read.subList(1, read.size());
        }
        if (left.isEmpty()) {
            this.added.set(this.added.get() + 1);
            return;
        }
        Document next = asShown();
        List<ObjectId> added = new ArrayList<>();
        List<Path> files = new ArrayList<>();
        try {
            for (Result.Read one : left) {
                ImportedDesign same = sameFile(next, one.source()).orElse(null);
                SourceFile source = same == null ? one.source() : same.file();
                StitchPlan stitches = same == null ? one.design().plan() : same.source();
                next = next.add(source, stitches, add.placement().place(next, stitches));
                added.add(new ObjectId(next.lastId()));
                files.add(one.design().file());
            }
        } catch (RuntimeException e) {
            System.getLogger(DesignViewModel.class.getName())
                    .log(System.Logger.Level.ERROR, "Placing an added design failed", e);
            reportFault();
            return;
        }
        if (change(added.size() == 1 ? "Add design" : "Add designs", next)) {
            addedFiles.addAll(files);
            pickDesigns(added);
            this.added.set(this.added.get() + 1);
        }
    }

    /**
     * Why a layout can't have designs with these numbers of stitches, one number for each design. A project couldn't
     * keep it.
     */
    private static Optional<String> tooMuch(List<Integer> stitches) {
        if (stitches.size() > Document.MOST_OBJECTS) {
            return Optional.of(TOO_MANY);
        }
        return stitches.stream().mapToLong(Integer::longValue).sum() > Document.MOST_STITCHES
                ? Optional.of("the layout would have more stitches than Stitchwren can work with.")
                : Optional.empty();
    }

    private static int stitchesOf(DesignObject object) {
        return switch (object) {
            case ImportedDesign imported -> imported.source().stitchCount();
        };
    }

    private static String cut(String name, int longest) {
        if (name.length() <= longest) {
            return name;
        }
        return name.substring(0, Character.isHighSurrogate(name.charAt(longest - 1)) ? longest - 1 : longest);
    }

    /** A design of the document that was read from the same file, so that both can share what is in memory. */
    private static Optional<ImportedDesign> sameFile(Document document, SourceFile file) {
        return document.objects().stream()
                .map(object -> switch (object) {
                    case ImportedDesign imported -> imported;
                })
                .filter(imported -> imported.file().equals(file))
                .findFirst();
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
        writingDocument = null;
        writingPlan = null;
        // A project holds the very document that is shown, so it counts as saved.
        markSaved(fromFile == null ? null : opened);
        history = History.EMPTY;
        gesture = null;
        selectedBlock.set(NO_BLOCK);
        fromProject = fromFile != null;
        addedFiles.clear();
        setPicked(Set.of());
        asOpened = opened;
        asRead = stitched;
        latestPlan++;
        behind = true;
        describe(asOpened);
        project.set(fromFile);
        design.set(new OpenDesign(asRead.plan(), read.name(), read.file(), read.warnings()));
        describeLayout();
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

    /** @param how what was to be done with the file, "opened" or "added" */
    private Result read(Path file, String how) {
        String name = file.getFileName() == null ? file.toString() : file.getFileName().toString();
        String title = name + " can't be " + how;
        boolean added = how.equals("added");
        learn(file);
        try {
            if (Files.notExists(file)) {
                return failed(title, "The file isn't there. It may have been moved, renamed or deleted.");
            }
            if (Files.isDirectory(file)) {
                return failed(title, added ? "This is a folder. Choose .pes or .dst files."
                        : "This is a folder. Choose a single .pes, .dst or .stitchwren file.");
            }
            if (ProjectFiles.isProject(name)) {
                return added
                        ? failed(title, "It is a project. A project can't be added, only opened.")
                        : readProject(file, title);
            }
            if (DesignCodecs.forFileName(name).isEmpty()) {
                return failed(title, added ? "Stitchwren adds .pes and .dst files only."
                        : "Stitchwren opens .pes, .dst and .stitchwren files only.");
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

    /**
     * The answer to a request to add files.
     *
     * @param follows whether a file was being opened when they were asked for
     * @param request the number of the last request to open at that time
     * @param opened  how often a file had replaced the layout then
     * @param failure why one of them couldn't be read, or null
     */
    private record Added(List<Path> files, boolean follows, long request, long opened, List<Result.Read> read,
                         Problem failure, Placement placement) {
    }

    /** One request to add files, and its answer once they are read. */
    private static final class Adding {
        private Added answer;
    }

    private record Calculation(Document document, long request) {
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
