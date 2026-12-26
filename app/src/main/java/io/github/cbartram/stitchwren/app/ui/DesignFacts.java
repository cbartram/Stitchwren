// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import java.util.Locale;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/**
 * The facts about the open design, the selected block and the machine, in the properties area.
 */
final class DesignFacts extends VBox {
    private final DesignViewModel designs;
    private final MachineViewModel machines;

    DesignFacts(DesignViewModel designs, MachineViewModel machines) {
        this.designs = designs;
        this.machines = machines;
        getStyleClass().add("section");
        designs.planProperty().addListener(_ -> update());
        designs.selectedBlockProperty().addListener(_ -> update());
        machines.machineProperty().addListener(_ -> update());
        machines.unitProperty().addListener(_ -> update());
        update();
    }

    private void update() {
        getChildren().clear();
        StitchPlan plan = designs.planProperty().get();
        if (plan == null) {
            Label hint = new Label("No design is open.");
            hint.getStyleClass().add("hint");
            getChildren().add(hint);
        } else {
            add("Name", designs.design().orElseThrow().name());
            add("Size", plan.bounds().map(this::size).orElse("No stitches"));
            add("Stitches", number(plan.stitchCount()));
            add("Thread changes", number(plan.threadChanges()));
            int selected = designs.selectedBlockProperty().get();
            if (selected != DesignViewModel.NO_BLOCK) {
                StitchBlock block = plan.blocks().get(selected);
                add("Selected block", (selected + 1) + " of " + plan.blocks().size());
                add("Thread", ThreadStripArea.threadName(block.thread()));
                add("Stitches in this block", number(block.stitchCount()));
            }
        }
        add("Machine", machines.machine().name());
        add("Sewing field", machines.unit().format(machines.machine().fieldWidthMm(),
                machines.machine().fieldHeightMm()));
    }

    private String size(Bounds bounds) {
        return machines.unit().format(bounds.width(), bounds.height());
    }

    private static String number(int value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    private void add(String name, String value) {
        Label heading = new Label(name);
        heading.getStyleClass().add("hint");
        Label text = new Label(value);
        text.setWrapText(true);
        text.setAccessibleText(name + ": " + value);
        getChildren().add(new VBox(heading, text));
    }
}
