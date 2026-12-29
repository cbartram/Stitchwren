// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.arrange.ArrangeViewModel;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

/** Adds designs to what is open: the button above the areas, the entry in the File menu and the cards. */
final class AddDesigns implements MenuSource {
    private static final String TITLE = "Add design…";

    private final Stage stage;
    private final DesignViewModel designs;
    private final ArrangeViewModel arrange;
    private Path lastFolder;

    AddDesigns(Stage stage, DesignViewModel designs, ArrangeViewModel arrange) {
        this.stage = stage;
        this.designs = designs;
        this.arrange = arrange;
    }

    /** Adds the design of a file, where there is room for it. */
    void add(Path file) {
        designs.add(List.of(file), arrange.placement());
    }

    Node button() {
        ActionButton button = ActionButton.words(TITLE, "Add a design to the hoop", this::choose);
        button.button().getStyleClass().remove("small");
        button.setMinWidth(Region.USE_PREF_SIZE);
        designs.designProperty().addListener(_ -> button.say(why()));
        button.say(why());
        return button;
    }

    @Override
    public List<MenuItem> fileItems() {
        MenuItem item = new MenuItem(TITLE);
        item.setOnAction(_ -> choose());
        designs.designProperty().addListener(_ -> item.setDisable(why() != null));
        item.setDisable(why() != null);
        return List.of(item);
    }

    /** Why nothing can be added, or null. With nothing open there is only opening. */
    private String why() {
        return designs.designProperty().get() == null ? "Open a design first." : null;
    }

    private void choose() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Add designs to the hoop");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Designs", "*.pes", "*.dst", "*.PES", "*.DST"),
                new FileChooser.ExtensionFilter("All files", "*.*"));
        if (lastFolder != null && lastFolder.toFile().isDirectory()) {
            chooser.setInitialDirectory(lastFolder.toFile());
        }
        List<File> files = SystemDialogs.of(stage).openSeveral(chooser, stage);
        if (files != null) {
            lastFolder = files.getFirst().toPath().getParent();
            designs.add(files.stream().map(File::toPath).toList(), arrange.placement());
        }
    }
}
