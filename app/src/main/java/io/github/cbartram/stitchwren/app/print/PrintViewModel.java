// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.print;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.LengthUnit;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.core.StitchPlan;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.BiFunction;
import javafx.beans.InvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;

/**
 * The dialog "Print a template". It shows the plan that is open, with its changed threads and fixes. Every method is
 * called on the user interface thread, and every property changes on it.
 */
public final class PrintViewModel {
    private final DesignViewModel designs;
    private final MachineViewModel machines;
    private final TextMeasure measure;
    private final Executor background;
    private final Executor userInterface;
    private final BiFunction<StitchPlan, Boolean, BufferedImage> drawing;
    private final ObjectProperty<PaperSize> paper;
    private final BooleanProperty pale = new SimpleBooleanProperty(this, "pale");
    private final ReadOnlyObjectWrapper<Template> template = new ReadOnlyObjectWrapper<>(this, "template");
    private final ReadOnlyStringWrapper message = new ReadOnlyStringWrapper(this, "message", "");
    private final ReadOnlyBooleanWrapper canPrint = new ReadOnlyBooleanWrapper(this, "canPrint");
    private final ReadOnlyBooleanWrapper busy = new ReadOnlyBooleanWrapper(this, "busy");
    private final InvalidationListener planChanged = _ -> draw();
    /** A change listener, because an invalidation listener fires only once while nobody reads the property. */
    private final ChangeListener<Boolean> workingChanged = (_, _, _) -> followWork();
    /** The plan that the latest drawing was started for, or null. */
    private StitchPlan drawnFor;
    private TemplateContent content;
    private BufferedImage picture;
    private long latestDrawing;
    /** Whether the last drawing failed. */
    private boolean failed;

    public PrintViewModel(DesignViewModel designs, MachineViewModel machines, TextMeasure measure,
                          Executor background, Executor userInterface, PaperSize usual) {
        this(designs, machines, measure, background, userInterface, usual, TemplatePicture::render);
    }

    /**
     * @param drawing makes the picture of a plan, pale or not
     */
    PrintViewModel(DesignViewModel designs, MachineViewModel machines, TextMeasure measure, Executor background,
                   Executor userInterface, PaperSize usual,
                   BiFunction<StitchPlan, Boolean, BufferedImage> drawing) {
        this.drawing = drawing;
        this.designs = designs;
        this.machines = machines;
        this.measure = measure;
        this.background = background;
        this.userInterface = userInterface;
        paper = new SimpleObjectProperty<>(this, "paper", usual);
        paper.addListener(_ -> show());
        pale.addListener(_ -> draw());
    }

    /** Draws the open design, and follows it until {@link #stop}. */
    public void start() {
        designs.planProperty().addListener(planChanged);
        designs.workingProperty().addListener(workingChanged);
        draw();
    }

    public void stop() {
        designs.planProperty().removeListener(planChanged);
        designs.workingProperty().removeListener(workingChanged);
        latestDrawing++;
    }

    public ObjectProperty<PaperSize> paperProperty() {
        return paper;
    }

    public BooleanProperty paleProperty() {
        return pale;
    }

    /** The pages for the chosen paper, or null while the design is drawn or when it doesn't fit. */
    public ReadOnlyObjectProperty<Template> templateProperty() {
        return template.getReadOnlyProperty();
    }

    /** What the person has to know: why nothing can be printed, or how printing went. Empty otherwise. */
    public ReadOnlyStringProperty messageProperty() {
        return message.getReadOnlyProperty();
    }

    public ReadOnlyBooleanProperty canPrintProperty() {
        return canPrint.getReadOnlyProperty();
    }

    /** Whether the print dialog of the system is open or the pages are on their way. */
    public ReadOnlyBooleanProperty busyProperty() {
        return busy.getReadOnlyProperty();
    }

    /**
     * Asks with the dialog of the system, then lays the page out again for the printer and paper that were picked
     * there. Nothing is printed when it doesn't fit them.
     */
    public void print(PrintDevice device) {
        Template shown = template.get();
        if (busy.get() || shown == null) {
            return;
        }
        if (!device.canAsk()) {
            message.set("Stitchwren can't show the print dialog of the system, so nothing was printed.");
            return;
        }
        TemplateContent printed = content;
        busy.set(true);
        try {
            Optional<PrintDevice.Job> job = device.ask(paper.get());
            if (job.isPresent()) {
                send(job.get(), printed, shown);
            } else {
                // JavaFX says the same when the person cancels and when the dialog of the system failed.
                message.set("Nothing was printed.");
            }
        } catch (PrintProblemException e) {
            message.set(e.getMessage());
        } catch (RuntimeException e) {
            System.getLogger(PrintViewModel.class.getName())
                    .log(System.Logger.Level.ERROR, "Printing failed", e);
            message.set("Printing didn't work. Look at the printer before you try again.");
        } finally {
            busy.set(false);
        }
    }

    /** Prints when the page of the printer has on it what the preview shows, and shows that page when it doesn't. */
    private void send(PrintDevice.Job job, TemplateContent printed, Template shown) {
        boolean sent = false;
        try {
            PageSize page = job.page();
            switch (TemplateLayout.lay(printed, page, measure)) {
                case TemplateLayout.TooSmall tooSmall ->
                        message.set(tooSmall(tooSmall, printed.unit()) + " Nothing was printed.");
                case TemplateLayout.Fits fits when fits.fieldShown() != shown.fieldShown() -> {
                    template.set(new Template(fits.pages(), shown.picture(), page, fits.fieldShown()));
                    message.set("Nothing was printed. The paper or printer that you picked gives another page than "
                            + "the preview had: the outline of the sewing field "
                            + (fits.fieldShown() ? "now fits on it." : "doesn't fit on it and is left out.")
                            + " This is the new page. Click \"Print…\" again and pick the same paper.");
                }
                case TemplateLayout.Fits fits -> {
                    sent = true;
                    if (!job.print(fits.pages(), shown.picture())) {
                        message.set("The system didn't take the pages. Look at the printer before you try again.");
                    } else {
                        int pages = fits.pages().size();
                        // JavaFX leaves a range of pages to the program, which doesn't follow one.
                        message.set("The system took the page to print it. Measure both rulers before you use it."
                                + (pages > 1 ? " All " + pages + " pages are printed, also when you chose only some."
                                        : ""));
                    }
                }
            }
        } finally {
            if (!sent) {
                job.cancel();
            }
        }
    }

    /** Draws anew when a newer plan is on its way, and when the shown one turns out to be the one after all. */
    private void followWork() {
        if (!designs.planIsCurrent() || drawnFor != designs.planProperty().get()) {
            draw();
        }
    }

    private void draw() {
        long request = ++latestDrawing;
        picture = null;
        content = null;
        failed = false;
        drawnFor = null;
        StitchPlan plan = designs.planProperty().get();
        // An older plan is never printed. The newer one gets drawn when it is there.
        if (!designs.planIsCurrent()) {
            show();
            return;
        }
        if (plan == null || plan.bounds().isEmpty()) {
            show();
            message.set("There are no stitches to print.");
            return;
        }
        content = TemplateContent.of(designs.design().orElseThrow().name(), plan, machines.field(), machines.unit());
        show();
        drawnFor = plan;
        boolean faded = pale.get();
        background.execute(() -> {
            BufferedImage drawn;
            try {
                drawn = drawing.apply(plan, faded);
            } catch (RuntimeException | OutOfMemoryError e) {
                System.getLogger(PrintViewModel.class.getName())
                        .log(System.Logger.Level.ERROR, "Drawing the template failed", e);
                userInterface.execute(() -> {
                    if (request == latestDrawing) {
                        failed = true;
                        show();
                    }
                });
                return;
            }
            userInterface.execute(() -> {
                if (request == latestDrawing) {
                    picture = drawn;
                    show();
                }
            });
        });
    }

    private void show() {
        message.set("");
        template.set(null);
        canPrint.set(false);
        if (!designs.planIsCurrent()) {
            message.set("Working out the design…");
            return;
        }
        if (failed) {
            message.set("Stitchwren couldn't draw this design for printing. Close this window and try again.");
            return;
        }
        if (content == null) {
            return;
        }
        PageSize page = paper.get().previewPage();
        switch (TemplateLayout.lay(content, page, measure)) {
            case TemplateLayout.TooSmall tooSmall -> message.set(tooSmall(tooSmall, content.unit()));
            case TemplateLayout.Fits fits -> {
                if (!fits.fieldShown()) {
                    message.set("The outline of the sewing field doesn't fit this paper and is left out. The design "
                            + "is still in its real size.");
                }
                if (picture != null) {
                    template.set(new Template(fits.pages(), picture, page, fits.fieldShown()));
                    canPrint.set(true);
                }
            }
        }
    }

    private static String tooSmall(TemplateLayout.TooSmall sizes, LengthUnit unit) {
        double mm = 1 / PageSize.POINTS_PER_MM;
        return "This page is too small. The design with its rulers needs "
                + unit.format(sizes.neededWidth() * mm, sizes.neededHeight() * mm) + ", but only "
                + unit.format(sizes.width() * mm, sizes.height() * mm)
                + " of the paper can be printed on. Choose larger paper.";
    }

    /**
     * @param picture    the design, at the size that the pages say
     * @param page       the printable part that the pages were laid out for
     * @param fieldShown whether the outline of the sewing field is on them
     */
    public record Template(List<TemplateLayout.Page> pages, BufferedImage picture, PageSize page,
                           boolean fieldShown) {
    }
}
