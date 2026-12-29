// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.LengthUnit;
import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import java.util.List;
import javafx.collections.ListChangeListener;
import javafx.event.ActionEvent;
import javafx.beans.property.BooleanProperty;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCombination;
import javafx.stage.Stage;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The menu bar. On a Mac it is the one at the top of the screen.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class MainMenu {
    static MenuBar create(Stage stage, Runnable openFile, Runnable close, Runnable quit, Menu edit,
                          BooleanProperty libraryShown, BooleanProperty propertiesShown, MachineViewModel machines,
                          List<MenuSource> sources) {
        boolean mac = System.getProperty("os.name").startsWith("Mac");
        Menu file = new Menu("File", null,
                item("Open…", "Shortcut+O", openFile));
        addSection(file, sources.stream().flatMap(source -> source.fileItems().stream()).toList());
        file.getItems().addAll(new SeparatorMenuItem(), item("Close window", "Shortcut+W", close));
        if (!mac) {
            // A Mac has its own Quit in the app menu.
            file.getItems().add(item("Quit", "Shortcut+Q", quit));
        }

        Menu view = new Menu("View", null,
                check("Show library", "Shortcut+Alt+L", libraryShown),
                check("Show properties", "Shortcut+Alt+I", propertiesShown),
                new SeparatorMenuItem());
        ToggleGroup units = new ToggleGroup();
        for (LengthUnit unit : LengthUnit.values()) {
            RadioMenuItem item = new RadioMenuItem(unit.title());
            item.setToggleGroup(units);
            item.setSelected(unit == machines.unit());
            item.setOnAction(_ -> machines.unitProperty().set(unit));
            machines.unitProperty().addListener((_, _, next) -> item.setSelected(unit == next));
            view.getItems().add(item);
        }
        addSection(view, sources.stream().flatMap(source -> source.viewItems().stream()).toList());
        view.getItems().addAll(new SeparatorMenuItem(), item("Full screen", mac ? "Shortcut+Ctrl+F" : "F11",
                () -> stage.setFullScreen(!stage.isFullScreen())));

        Menu window = new Menu("Window", null, item("Minimize", "Shortcut+M", () -> stage.setIconified(true)));
        MenuBar bar = new MenuBar(file, edit, view, window);
        bar.setUseSystemMenuBar(true);
        return bar;
    }

    /**
     * Runs the action before whatever any entry of the menus does, also entries that are added later. An entry that is
     * about typing is left out.
     */
    static void beforeEach(List<? extends MenuItem> items, Runnable action) {
        items.forEach(item -> before(item, action));
    }

    private static void before(MenuItem item, Runnable action) {
        if (item instanceof Menu menu) {
            beforeEach(menu.getItems(), action);
            menu.getItems().addListener((ListChangeListener<MenuItem>) change -> {
                while (change.next()) {
                    beforeEach(change.getAddedSubList(), action);
                }
            });
        } else if (!item.getProperties().containsKey(NumberField.ABOUT_TYPING)) {
            // A handler that was added runs before the one that is set with setOnAction.
            item.addEventHandler(ActionEvent.ACTION, _ -> action.run());
        }
    }

    /** Adds a separator and the items, or nothing when there are none. */
    static void addSection(Menu menu, List<MenuItem> items) {
        if (!items.isEmpty()) {
            menu.getItems().add(new SeparatorMenuItem());
            menu.getItems().addAll(items);
        }
    }

    private static MenuItem item(String title, String shortcut, Runnable action) {
        MenuItem item = new MenuItem(title);
        item.setAccelerator(KeyCombination.valueOf(shortcut));
        item.setOnAction(_ -> action.run());
        return item;
    }

    private static CheckMenuItem check(String title, String shortcut, BooleanProperty value) {
        CheckMenuItem item = new CheckMenuItem(title);
        item.setAccelerator(KeyCombination.valueOf(shortcut));
        item.selectedProperty().bindBidirectional(value);
        return item;
    }
}
