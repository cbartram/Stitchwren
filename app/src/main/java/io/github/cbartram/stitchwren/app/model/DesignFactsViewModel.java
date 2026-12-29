// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.rules.HoopFit;
import io.github.cbartram.stitchwren.engine.document.Finishing;
import io.github.cbartram.stitchwren.engine.estimate.SewingTime;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Severity;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.DesignCodecs;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.Locale;
import java.util.concurrent.Executor;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;

/**
 * What the properties area says about the plan to sew: its facts, its threads and what is wrong with it. All of it
 * follows {@link DesignViewModel#planProperty()} and the unit of length. Every method is called on the user interface
 * thread, and every property changes on it.
 */
public final class DesignFactsViewModel {
    private final DesignViewModel designs;
    private final MachineViewModel machines;
    private final Executor background;
    private final Executor userInterface;
    private final ReadOnlyObjectWrapper<List<Fact>> facts = new ReadOnlyObjectWrapper<>(this, "facts", List.of());
    private final ReadOnlyObjectWrapper<List<Fact>> machineFacts =
            new ReadOnlyObjectWrapper<>(this, "machineFacts", List.of());
    private final ReadOnlyObjectWrapper<List<ThreadRow>> threads =
            new ReadOnlyObjectWrapper<>(this, "threads", List.of());
    private final ReadOnlyObjectWrapper<List<Finding>> findings =
            new ReadOnlyObjectWrapper<>(this, "findings", List.of());
    private final ReadOnlyStringWrapper checkStatus = new ReadOnlyStringWrapper(this, "checkStatus", "");
    private final ReadOnlyObjectWrapper<StitchPlan> checkedPlan = new ReadOnlyObjectWrapper<>(this, "checkedPlan");
    /** Read in the background to skip a check that nobody waits for anymore. */
    private volatile long latestCheck;
    /** The plan of the latest check that was started, or null. */
    private StitchPlan checking;

    /**
     * @param background    runs the check of the plan
     * @param userInterface runs what changes the properties
     */
    public DesignFactsViewModel(DesignViewModel designs, MachineViewModel machines, Executor background,
                                Executor userInterface) {
        this.designs = designs;
        this.machines = machines;
        this.background = background;
        this.userInterface = userInterface;
        designs.planProperty().addListener(_ -> {
            showFacts();
            showThreads();
            check();
        });
        // A change listener, because an invalidation listener fires only once while nobody reads the property.
        designs.workingProperty().addListener((_, _, _) -> {
            // A plan that stayed the same while another one was worked out is checked again.
            if (!designs.planIsCurrent() || checking != designs.planProperty().get()) {
                check();
            }
        });
        // A project that was just saved gives the layout another name.
        designs.nameProperty().addListener((_, _, _) -> showFacts());
        machines.machineProperty().addListener(_ -> {
            showFacts();
            check();
        });
        machines.unitProperty().addListener(_ -> {
            showFacts();
            check();
        });
        showFacts();
        showThreads();
        check();
    }

    /** The facts about the plan. Empty while no design is open. */
    public ReadOnlyObjectProperty<List<Fact>> factsProperty() {
        return facts.getReadOnlyProperty();
    }

    public ReadOnlyObjectProperty<List<Fact>> machineFactsProperty() {
        return machineFacts.getReadOnlyProperty();
    }

    /** One row for each block, in sewing order. */
    public ReadOnlyObjectProperty<List<ThreadRow>> threadsProperty() {
        return threads.getReadOnlyProperty();
    }

    /** What the check of the plan found, errors first. */
    public ReadOnlyObjectProperty<List<Finding>> findingsProperty() {
        return findings.getReadOnlyProperty();
    }

    /**
     * The plan that the findings belong to, or null while a check runs or no design is open. Only when this is the very
     * plan that is open may a finding's fix be offered.
     */
    public ReadOnlyObjectProperty<StitchPlan> checkedPlanProperty() {
        return checkedPlan.getReadOnlyProperty();
    }

    /** Says that the check still runs or that it found nothing. Empty when the findings speak for themselves. */
    public ReadOnlyStringProperty checkStatusProperty() {
        return checkStatus.getReadOnlyProperty();
    }

    /** The name of a thread, or its color as a number when it has no name. */
    public static String threadName(ThreadColor thread) {
        return thread.name().isBlank() ? thread.hex() : thread.name();
    }

    /** A time in whole minutes, and in hours from one hour on. Anything under a minute and a half is one minute. */
    static String about(Duration time) {
        long minutes = Math.max(1, Math.round(time.toMillis() / 60_000.0));
        long hours = minutes / 60;
        long rest = minutes % 60;
        if (hours == 0) {
            return "About " + counted(rest, "minute");
        }
        return "About " + counted(hours, "hour") + (rest == 0 ? "" : " " + counted(rest, "minute"));
    }

    private static String counted(long count, String noun) {
        return number(count) + " " + noun + (count == 1 ? "" : "s");
    }

    /** For example "1 stitch" or "1,200 stitches". */
    public static String stitches(int count) {
        return number(count) + (count == 1 ? " stitch" : " stitches");
    }

    private static String number(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    private void showFacts() {
        MachineProfile machine = machines.machine();
        LengthUnit unit = machines.unit();
        machineFacts.set(List.of(new Fact("Machine", machine.name()),
                new Fact("Sewing field", unit.format(machine.fieldWidthMm(), machine.fieldHeightMm()))));
        StitchPlan plan = designs.planProperty().get();
        if (plan == null) {
            facts.set(List.of());
            return;
        }
        int stitches = plan.stitchCount();
        List<Fact> found = new ArrayList<>(List.of(
                new Fact("Name", designs.name()),
                new Fact("Size", HoopFit.written(plan).map(bounds -> size(bounds, unit)).orElse("No stitches")),
                new Fact("Stitches", number(stitches)),
                new Fact("Thread changes", number(plan.threadChanges())),
                new Fact("Sewing time (estimate)",
                        stitches == 0 ? "Nothing to sew" : about(SewingTime.estimate(plan, machine)))));
        finished(designs.finishing()).ifPresent(found::add);
        facts.set(List.copyOf(found));
    }

    /** How many ends of the thread were locked and how many trims were added, when there is anything to say. */
    private static Optional<Fact> finished(Finishing finishing) {
        if (finishing.locks() == 0 && finishing.trims() == 0) {
            return Optional.empty();
        }
        String text = counted(finishing.locks(), "thread end") + " locked, " + counted(finishing.trims(), "trim")
                + " added";
        return Optional.of(new Fact("Locks and trims", text));
    }

    private static String size(Bounds bounds, LengthUnit unit) {
        return unit.format(bounds.width(), bounds.height());
    }

    private void showThreads() {
        StitchPlan plan = designs.planProperty().get();
        List<ThreadRow> rows = new ArrayList<>();
        if (plan != null) {
            for (StitchBlock block : plan.blocks()) {
                rows.add(new ThreadRow(rows.size() + 1, threadName(block.thread()), block.thread().rgb(),
                        stitches(block.stitchCount())));
            }
        }
        threads.set(List.copyOf(rows));
    }

    /**
     * Checks the plan in the background, the way saving it in the preferred format of the machine would. The findings
     * of the check before go at once, because neither their words nor their fixes may fit what is open now.
     */
    private void check() {
        long request = ++latestCheck;
        checking = null;
        findings.set(List.of());
        checkedPlan.set(null);
        StitchPlan plan = designs.planProperty().get();
        if (plan == null) {
            checkStatus.set("");
            return;
        }
        checkStatus.set("Checking the layout…");
        // A newer plan is on its way, and it gets checked when it is there.
        if (!designs.planIsCurrent()) {
            return;
        }
        checking = plan;
        MachineProfile machine = machines.machine();
        LengthUnit unit = machines.unit();
        String name = designs.baseName();
        List<Finding> read = designs.layoutFindings(machine);
        List<LayoutFindings.Design> placed = designs.layoutDesigns();
        background.execute(() -> {
            if (request != latestCheck) {
                return;
            }
            List<Finding> result = Stream.concat(
                            LayoutFindings.say(find(plan, name, machine, unit), plan, placed, machine, unit).stream(),
                            read.stream())
                    .sorted(Comparator.comparing(Finding::severity))
                    .toList();
            userInterface.execute(() -> {
                if (request == latestCheck) {
                    checkedPlan.set(plan);
                    findings.set(result);
                    checkStatus.set(result.isEmpty() ? "No problems found for the " + machine.name() + "." : "");
                }
            });
        });
    }

    private static List<Finding> find(StitchPlan plan, String name, MachineProfile machine, LengthUnit unit) {
        try {
            DesignCodec codec = DesignCodecs.forFileName("design." + machine.formats().getFirst()).orElseThrow();
            return DesignFiles.check(plan, codec, name, machine, unit);
        } catch (IOException | RuntimeException e) {
            System.getLogger(DesignFactsViewModel.class.getName())
                    .log(System.Logger.Level.ERROR, "Checking the design failed", e);
            return List.of(new Finding(Severity.ERROR, "CHECK_FAILED",
                    "Stitchwren couldn't check this layout, so it may not sew as shown."));
        }
    }

    /** One fact, such as the size. */
    public record Fact(String name, String value) {
    }

    /**
     * One block of the thread list.
     *
     * @param number counted from 1 in sewing order
     * @param rgb    the color as 0xRRGGBB
     */
    public record ThreadRow(int number, String name, int rgb, String stitches) {
    }
}
