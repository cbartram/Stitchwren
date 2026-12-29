// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.arrange.ArrangeViewModel;
import io.github.cbartram.stitchwren.app.arrange.ArrangeViewModel.Action;
import io.github.cbartram.stitchwren.app.arrange.ArrangeViewModel.Measure;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.app.model.ShortText;
import io.github.cbartram.stitchwren.engine.arrange.Density;
import io.github.cbartram.stitchwren.engine.validate.Severity;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.UnaryOperator;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;

/**
 * The tab "Designs": the list of designs in sewing order, and below it the numbers and buttons of the picked ones, see
 * {@link ListAndRest}.
 */
final class DesignsTab implements SideTab {
    private static final String ORDER = "\"Fewer thread changes\" sews the designs in another order than this list.";
    /** The longest that the line about the size can be, for each way. */
    private static final String[] LONGEST_SCALES = {
        "Most changed: scaled to 500 %. Stitches lie 400 % further apart. Gaps between the rows are likely.",
        "Most changed: scaled to 20 %. Stitches lie 80 % closer together. Sewing can easily fail like this."
    };

    /** How wide a name may be in the line about designs on each other, so that the line stays in its room. */
    private static final double NAME_WIDTH = 90;
    /** A name without a place to break it, which is cut to that width. */
    private static final String WIDE_NAME = "W".repeat(40);

    private final ArrangeViewModel arrange;
    private final VBox content;
    private final Label none = wrapped("No design is open.");
    private final DesignList list;
    private final Label order = wrapped("");
    private final Label title = new Label();
    private final Map<Measure, NumberField> numbers = new EnumMap<>(Measure.class);
    private final Label scale = wrapped("");
    private final Map<Action, ActionButton> buttons = new EnumMap<>(Action.class);
    private final Label against = wrapped("");
    private final Hyperlink saving = new Hyperlink();
    private final Label onTop = wrapped("");
    /** Room for that line, from two designs on. */
    private final StackPane stacked;
    private final VBox picked;

    /** @param showSwitch leads to the switch for fewer thread changes */
    DesignsTab(ArrangeViewModel arrange, DesignViewModel designs, Executor background, Runnable showSwitch) {
        this.arrange = arrange;
        list = new DesignList(arrange, designs, background);
        for (Measure measure : Measure.values()) {
            numbers.put(measure, new NumberField(arrange, designs, measure));
        }
        title.getStyleClass().add("part-title");
        title.setMnemonicParsing(false);
        ReferencePicker reference = new ReferencePicker(arrange.reference(), arrange::setReference);
        HBox position = new HBox(8, reference, numbers.get(Measure.ACROSS), numbers.get(Measure.DOWN));
        position.getStyleClass().add("positions");
        for (Measure measure : List.of(Measure.ACROSS, Measure.DOWN, Measure.WIDTH, Measure.HEIGHT, Measure.ANGLE)) {
            HBox.setHgrow(numbers.get(measure), Priority.ALWAYS);
            numbers.get(measure).setMinWidth(0);
            numbers.get(measure).field().setMinWidth(0);
        }
        HBox size = new HBox(8, numbers.get(Measure.WIDTH), numbers.get(Measure.HEIGHT), numbers.get(Measure.ANGLE));

        scale.getStyleClass().add("scale-note");
        FlowPane change = row(words("Turn 90°", Action.TURN), drawn(Icons.MIRROR_ACROSS, Action.MIRROR_ACROSS),
                drawn(Icons.MIRROR_DOWN, Action.MIRROR_DOWN), words("Duplicate", Action.DUPLICATE),
                words("Center", Action.CENTER), words("Fit to the hoop", Action.FIT));
        FlowPane lineUp = row(drawn(Icons.LEFT, Action.LEFT), drawn(Icons.MIDDLE_ACROSS, Action.MIDDLE_ACROSS),
                drawn(Icons.RIGHT, Action.RIGHT), drawn(Icons.TOP, Action.TOP),
                drawn(Icons.MIDDLE_DOWN, Action.MIDDLE_DOWN), drawn(Icons.BOTTOM, Action.BOTTOM));
        FlowPane spaceOut = row(drawn(Icons.SPACE_ACROSS, Action.SPACE_ACROSS),
                drawn(Icons.SPACE_DOWN, Action.SPACE_DOWN));
        // Nothing that can be clicked moves because a value was taken: each line that comes or grows has its room.
        StackPane scaled = room(scale, sized(LONGEST_SCALES[0]), sized(LONGEST_SCALES[1]));
        picked = new VBox(title, position, size, scaled, change, against, lineUp, new Label("Space out"), spaceOut);
        picked.getStyleClass().add("arrange-controls");

        saving.setWrapText(true);
        saving.getStyleClass().add("saving");
        saving.setOnAction(_ -> {
            saving.setVisited(false);
            showSwitch.run();
        });
        order.getStyleClass().addAll("hint", "order-note");
        none.getStyleClass().addAll("hint", "nothing");
        VBox notes = new VBox(saving, order);
        Hyperlink longestSaving =
                new Hyperlink("Sewing in another order would save 999 thread changes. Show the switch.");
        longestSaving.setWrapText(true);
        longestSaving.getStyleClass().add("saving");
        Label longestOrder = wrapped(ORDER);
        longestOrder.getStyleClass().addAll("hint", "order-note");
        onTop.getStyleClass().add("scale-note");
        Label longestOnTop = sized("");
        stacked = room(onTop, longestOnTop);
        // The room is for the widest names in the font of the theme, which is only there once the style is applied.
        onTop.fontProperty().addListener(_ -> {
            longestOnTop.setText(new ArrangeViewModel.OnTop(WIDE_NAME, List.of(WIDE_NAME, WIDE_NAME))
                    .text(this::cut));
            show(arrange.panel());
        });
        longestOnTop.setText(new ArrangeViewModel.OnTop(WIDE_NAME, List.of(WIDE_NAME, WIDE_NAME)).text(this::cut));
        stacked.getStyleClass().add("on-top");
        VBox rest = new VBox(stacked, picked, room(notes, longestSaving, longestOrder));
        ScrollPane pane = new ScrollPane();
        pane.setContent(new ListAndRest(pane, none, list, rest));
        pane.setFitToWidth(true);
        pane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        pane.setFocusTraversable(false);
        pane.getStyleClass().add("when-short");
        followFocus(pane);
        pane.setMinHeight(0);
        pane.setPrefHeight(0);
        VBox.setVgrow(pane, Priority.ALWAYS);
        content = new VBox(pane);
        content.getStyleClass().add("designs-tab");
        content.getStylesheets().add(DesignsTab.class.getResource("designs.css").toExternalForm());
        for (Node node : List.of(none, list, order, against, saving, picked, stacked)) {
            node.managedProperty().bind(node.visibleProperty());
        }
        arrange.panelProperty().addListener(_ -> show(arrange.panel()));
        show(arrange.panel());
    }

    @Override
    public String title() {
        return "Designs";
    }

    @Override
    public Node content() {
        return content;
    }

    private void show(ArrangeViewModel.Panel panel) {
        boolean any = !panel.rows().isEmpty();
        none.setText(panel.open() ? "The hoop is empty. Add a design." : "No design is open.");
        none.setVisible(!any);
        list.setVisible(any);
        list.show(panel.rows(), panel.picked());
        list.getParent().requestLayout();
        order.setText(panel.order());
        order.setVisible(any && !panel.order().isEmpty());

        stacked.setVisible(panel.rows().size() > 1);
        String whole = panel.onTop().text(UnaryOperator.identity());
        onTop.setText(panel.onTop().text(this::cut));
        onTop.setGraphic(whole.isEmpty() ? null : FindingList.symbol(Severity.WARNING));
        onTop.setAccessibleText(whole.isEmpty() ? "" : "Warning. " + whole);
        onTop.setTooltip(whole.isEmpty() ? null : new Tooltip(whole));

        picked.setVisible(!panel.picked().isEmpty());
        title.setText(panel.title());
        List<Runnable> left = new ArrayList<>();
        numbers.forEach((measure, field) ->
                left.add(field.show(panel.values().get(measure), panel.picked())));
        String size = panel.scale().isEmpty() ? "Original size." : panel.scale();
        scale.setText(size);
        boolean warn = panel.level() != Density.Level.FINE;
        scale.setGraphic(warn ? FindingList.symbol(Severity.WARNING) : null);
        scale.setAccessibleText((warn ? "Warning. " : "") + size);
        buttons.forEach((action, button) -> button.say(panel.off().get(action)));
        against.setText(panel.against());
        saving.setText(panel.saving().isEmpty() ? "" : panel.saving() + " Show the switch.");
        saving.setVisible(!panel.saving().isEmpty());
        // Last, because each of these changes the layout, which shows it anew.
        left.forEach(Runnable::run);
    }

    /** The name, with its middle left out when it is wider than the line about designs on each other allows. */
    private String cut(String name) {
        Text measure = new Text();
        measure.setFont(onTop.getFont());
        String shown = name;
        for (int longest = name.length(); longest > 3; longest--) {
            shown = ShortText.middle(name, longest);
            measure.setText(shown);
            if (measure.getLayoutBounds().getWidth() <= NAME_WIDTH) {
                break;
            }
        }
        return shown;
    }

    /** Room for the longest that these lines can be, whatever they say now. */
    private static StackPane room(Node shown, Node... longest) {
        StackPane room = new StackPane();
        for (Node line : longest) {
            line.setVisible(false);
            room.getChildren().add(line);
        }
        room.getChildren().add(shown);
        room.setAlignment(Pos.TOP_LEFT);
        return room;
    }

    private static Label sized(String text) {
        Label label = wrapped(text);
        label.getStyleClass().add("scale-note");
        label.setGraphic(FindingList.symbol(Severity.WARNING));
        return label;
    }

    /**
     * Brings what gets the focus into view. Not while the mouse is down on it, or it would move away from under the
     * click. In the list it is the focused row.
     */
    private void followFocus(ScrollPane pane) {
        pane.sceneProperty().addListener((_, _, scene) -> {
            if (scene != null) {
                scene.focusOwnerProperty().addListener((_, _, focused) -> {
                    for (Node node = focused == list ? null : focused; node != null; node = node.getParent()) {
                        if (node == pane.getContent() && !focused.isPressed()) {
                            Platform.runLater(() -> ScrollAreas.reveal(pane, focused));
                        }
                    }
                    revealRow(pane);
                });
            }
        });
        list.getFocusModel().focusedIndexProperty().addListener(_ -> revealRow(pane));
    }

    private void revealRow(ScrollPane pane) {
        Platform.runLater(() -> {
            int row = list.getFocusModel().getFocusedIndex();
            if (list.isFocused() && !list.isPressed() && row >= 0) {
                double top = list.getLayoutY() + row * DesignList.ROW;
                ScrollAreas.reveal(pane, top, top + DesignList.ROW + ListAndRest.BORDER);
            }
        });
    }

    private ActionButton words(String text, Action action) {
        ActionButton button = ActionButton.words(text, action.title(), () -> arrange.run(action));
        buttons.put(action, button);
        return button;
    }

    private ActionButton drawn(String drawing, Action action) {
        ActionButton button = ActionButton.picture(Icons.of(drawing), action.title(), () -> arrange.run(action));
        buttons.put(action, button);
        return button;
    }

    private static FlowPane row(Node... nodes) {
        FlowPane row = new FlowPane(6, 6, nodes);
        row.setMinWidth(0);
        return row;
    }

    private static Label wrapped(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMinHeight(Label.USE_PREF_SIZE);
        return label;
    }
}
