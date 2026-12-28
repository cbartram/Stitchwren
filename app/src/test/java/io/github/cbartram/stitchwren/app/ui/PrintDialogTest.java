// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.print.PaperSize;
import io.github.cbartram.stitchwren.app.print.PrintDevice;
import io.github.cbartram.stitchwren.app.print.PrintViewModel;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PrintDialogTest {
    @TempDir
    Path folder;

    @Test
    void tellsAScreenReaderAboutThePageAndWhatPrintingGave() throws Exception {
        Path file = Files.write(folder.resolve("rose.pes"),
                new PesCodec().write(SmallDesign.plan(), new WriteOptions("rose")));
        // Stands for the printers of the computer, which no test touches. Its dialog is always cancelled.
        PrintDevice device = new PrintDevice() {
            @Override
            public boolean canAsk() {
                return true;
            }

            @Override
            public Optional<Job> ask(PaperSize paper) {
                return Optional.empty();
            }
        };
        FxToolkit.start();

        FxToolkit.run(() -> {
            DesignViewModel designs = new DesignViewModel(DesignFiles::read, Runnable::run, Runnable::run);
            designs.open(file);
            PrintViewModel model = new PrintViewModel(designs,
                    new MachineViewModel(MachineProfiles.load("brother-se700")), PageNodes::textWidth,
                    Runnable::run, Runnable::run, PaperSize.A4);
            model.start();
            PrintDialog dialog = new PrintDialog(null, model, device);
            var preview = dialog.getDialogPane().getContent().lookup(".page-preview");
            assertThat(preview).isNotNull();
            assertThat(preview.isFocusTraversable()).isTrue();
            assertThat(preview.getAccessibleText()).contains("Preview", "rose.pes");

            model.print(device);

            ButtonType print = dialog.getDialogPane().getButtonTypes().stream()
                    .filter(type -> type.getButtonData() == ButtonBar.ButtonData.OK_DONE)
                    .findFirst()
                    .orElseThrow();
            assertThat(((Button) dialog.getDialogPane().lookupButton(print)).getAccessibleHelp())
                    .isEqualTo("Nothing was printed.");
            dialog.detach();
            model.stop();
            return null;
        });
    }

    @Test
    void givesThePrintDialogNoOwnerOnAMac() {
        assertThat(SystemPrintDevice.ownsItsDialog("Mac OS X")).isFalse();
        assertThat(SystemPrintDevice.ownsItsDialog("Windows 11")).isTrue();
    }
}
