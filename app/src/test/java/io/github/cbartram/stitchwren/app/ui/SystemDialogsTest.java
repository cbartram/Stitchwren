// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaCall;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.EvaluationResult;
import java.util.ArrayList;
import java.util.List;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.Dialog;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

/** No test may put anything on the screen of whoever runs it. */
// The theme is one for the whole program.
@Isolated
class SystemDialogsTest {
    private static List<MenuItem> entries(List<? extends MenuItem> items) {
        List<MenuItem> found = new ArrayList<>();
        for (MenuItem item : items) {
            if (item instanceof Menu menu) {
                found.addAll(entries(menu.getItems()));
            } else {
                found.add(item);
            }
        }
        return found;
    }

    @Test
    void everyEntryOfTheMenusCanBeUsedAndNothingReachesTheScreen() throws Exception {
        TestWindow window = TestWindow.open(1440, 900, 4, List.of());
        List<Throwable> thrown = new ArrayList<>();

        window.run(() -> {
            Thread thread = Thread.currentThread();
            Thread.UncaughtExceptionHandler before = thread.getUncaughtExceptionHandler();
            thread.setUncaughtExceptionHandler((_, e) -> thrown.add(e));
            try {
                MenuBar bar = window.only(MenuBar.class);
                entries(bar.getMenus()).forEach(MenuItem::fire);
            } finally {
                thread.setUncaughtExceptionHandler(before);
            }
        });
        window.layout();

        assertThat(thrown).isEmpty();
        assertThat(window.dialogs.asked).contains("printer", "quit")
                .anyMatch(asked -> asked.startsWith("open: "))
                .anyMatch(asked -> asked.startsWith("open several: "))
                .anyMatch(asked -> asked.startsWith("folder: "))
                .anyMatch(asked -> asked.startsWith("save: "))
                .anyMatch(asked -> asked.startsWith("dialog: "));
    }

    @Test
    void theRealOneRefusesWhileTestsRun() throws Exception {
        FxToolkit.start();

        assertThatIllegalStateException().isThrownBy(() -> SystemDialogs.REAL.printer(() -> null));
        assertThatIllegalStateException()
                .isThrownBy(() -> SystemDialogs.REAL.open(new FileChooser(), null));
        assertThatIllegalStateException().isThrownBy(SystemDialogs.REAL::quit);
    }

    /** Whether a call puts something on the screen beside the main window, prints or ends the program. */
    private static boolean leaves(JavaCall<?> call) {
        JavaClass owner = call.getTargetOwner();
        String name = call.getName();
        boolean shows = name.equals("show") || name.equals("showAndWait");
        // Dialogs, among them every Alert, and stages and other windows. Menus and tooltips take an argument.
        boolean window = shows && call.getTarget().getRawParameterTypes().isEmpty()
                && (owner.isAssignableTo(Dialog.class) || owner.isAssignableTo(Window.class));
        boolean chooser = name.startsWith("show") && name.endsWith("Dialog") && owner.getName().endsWith("Chooser");
        boolean printer = name.equals("createPrinterJob");
        boolean ends = (name.equals("exit") || name.equals("halt")) && (owner.isEquivalentTo(Platform.class)
                || owner.isEquivalentTo(System.class) || owner.isEquivalentTo(Runtime.class));
        return window || chooser || printer || ends;
    }

    /**
     * The classes for that, the runs without a person, the end of the program after a save that never ended, and the
     * main window, which shows itself.
     */
    private static boolean allowed(JavaCall<?> call) {
        String from = call.getOriginOwner().getName().replaceAll("\\$.*", "").replaceAll(".*\\.", "");
        return List.of("SystemDialogs", "SystemPrintDevice", "MeasureRun", "SmokeRun").contains(from)
                || from.equals("StitchwrenApp") && call.getName().equals("halt")
                || from.equals("MainWindow") && call.getOrigin().getName().equals("show");
    }

    private static ArchRule onlyTheAllowedLeaveTheWindow() {
        return noClasses().should().callMethodWhere(DescribedPredicate.describe("leaves the window",
                call -> leaves(call) && !allowed(call)));
    }

    @Test
    void onlyOneClassShowsDialogsOrPrintersOrEndsTheProgram() {
        onlyTheAllowedLeaveTheWindow().check(new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("io.github.cbartram.stitchwren.app"));
    }

    /** Never run: it is here to be found. */
    private static final class Forbidden {
        private static void everything(Dialog<?> dialog, Alert alert, Stage stage) {
            dialog.show();
            alert.showAndWait();
            stage.show();
            System.exit(0);
        }
    }

    @Test
    void theRuleFindsDialogsAlertsStagesAndExits() {
        EvaluationResult found = onlyTheAllowedLeaveTheWindow()
                .evaluate(new ClassFileImporter().importClasses(Forbidden.class));

        assertThat(found.getFailureReport().getDetails()).hasSize(4);
    }
}
