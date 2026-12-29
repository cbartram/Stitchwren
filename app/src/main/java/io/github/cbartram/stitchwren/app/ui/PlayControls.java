// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.watch.Speed;
import io.github.cbartram.stitchwren.app.watch.WatchViewModel;
import io.github.cbartram.stitchwren.app.watch.WatchViewModel.Direction;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.MenuButton;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.shape.SVGPath;

/** The buttons that play the design backward and forward, and how fast. */
final class PlayControls extends HBox {
    private static final String FORWARD = "M0 0 L10 6 L0 12 Z";
    private static final String BACKWARD = "M10 0 L0 6 L10 12 Z";
    private static final String PAUSE = "M0 0 H3.5 V12 H0 Z M6.5 0 H10 V12 H6.5 Z";
    /** The names of the speeds differ in length, and the button stays as wide as it is. */
    private static final double SPEED_WIDTH = 132;
    /** Without the name, in a narrow window, where the parts need the room. */
    private static final double SMALL_SPEED_WIDTH = 40;

    private final SVGPath backIcon = icon();
    private final SVGPath playIcon = icon();
    private final Button back = new Button(null, backIcon);
    private final Button play = new Button(null, playIcon);

    private final BooleanProperty compact = new SimpleBooleanProperty(this, "compact");
    private final MenuButton speeds;

    PlayControls(WatchViewModel watch) {
        getStyleClass().add("play-controls");
        back.setOnAction(_ -> watch.toggle(Direction.BACKWARD));
        play.setOnAction(_ -> watch.toggle(Direction.FORWARD));
        watch.directionProperty().addListener((_, _, direction) -> show(direction));
        show(watch.direction());
        speeds = speeds(watch);
        speeds.textProperty().bind(Bindings.createStringBinding(
                () -> compact.get() ? "" : watch.speedProperty().get().title(), compact, watch.speedProperty()));
        speeds.getTooltip().textProperty().bind(watch.speedProperty()
                .map(speed -> "How fast the design plays: " + speed.title()));
        compact.addListener(_ -> size());
        size();
        speeds.accessibleTextProperty().bind(watch.speedProperty()
                .map(speed -> "How fast the design plays: " + speed.title()));
        // A screen reader speaks of what has the focus, so a change of thread is said by the button that plays.
        watch.saidProperty().addListener((_, _, said) -> {
            if (!said.isEmpty()) {
                Button playing = watch.direction() == Direction.BACKWARD ? back : play;
                playing.setAccessibleText("Pause. " + said);
            }
        });
        getChildren().addAll(back, play, speeds);
    }

    /** Whether there is only room for the small form. */
    BooleanProperty compactProperty() {
        return compact;
    }

    private void size() {
        double width = compact.get() ? SMALL_SPEED_WIDTH : SPEED_WIDTH;
        speeds.setMinWidth(width);
        speeds.setPrefWidth(width);
        speeds.setMaxWidth(width);
    }

    private static SVGPath icon() {
        SVGPath icon = new SVGPath();
        icon.getStyleClass().add("play-icon");
        return icon;
    }

    private static MenuButton speeds(WatchViewModel watch) {
        MenuButton button = new MenuButton();
        button.setTooltip(new Tooltip());
        ToggleGroup group = new ToggleGroup();
        for (Speed speed : Speed.values()) {
            RadioMenuItem item = new RadioMenuItem(speed.title());
            item.setToggleGroup(group);
            item.setSelected(speed == watch.speedProperty().get());
            item.setOnAction(_ -> watch.speedProperty().set(speed));
            button.getItems().add(item);
        }
        CheckMenuItem stop = new CheckMenuItem("Stop at each thread change");
        stop.selectedProperty().bindBidirectional(watch.stopAtChangesProperty());
        button.getItems().addAll(new SeparatorMenuItem(), stop);
        return button;
    }

    private void show(Direction direction) {
        label(back, backIcon, direction == Direction.BACKWARD ? PAUSE : BACKWARD,
                direction == Direction.BACKWARD ? "Pause" : "Play backward");
        label(play, playIcon, direction == Direction.FORWARD ? PAUSE : FORWARD,
                direction == Direction.FORWARD ? "Pause" : "Play");
    }

    private static void label(Button button, SVGPath icon, String shape, String text) {
        icon.setContent(shape);
        button.setAccessibleText(text);
        button.setTooltip(new Tooltip(text));
    }
}
