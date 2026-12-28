// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.FindMachineViewModel;
import io.github.cbartram.stitchwren.wifi.search.FoundMachine;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.collections.ListChangeListener;
import javafx.event.ActionEvent;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * The dialog "Find my machine". It only shows what {@link FindMachineViewModel} says. Nothing is searched until the
 * person clicks, and closing it ends what runs.
 */
final class FindMachineDialog extends Dialog<Void> {
    private static final double WIDTH = 500;

    private final FindMachineViewModel model;
    private final VBox rows = new VBox(10);
    private final ToggleGroup choice = new ToggleGroup();
    private final ObjectProperty<FindMachineViewModel.Row> selected = new SimpleObjectProperty<>();
    private final Map<FindMachineViewModel.Row, Node> shown = new HashMap<>();
    private final ScrollPane scroll = new ScrollPane();
    private final HeldEnter enter = new HeldEnter();
    private boolean picked;
    private final TextField address = new TextField();
    private final Button search = new Button("Search");
    /** What the dialog watches on the memory, which lives longer than it. */
    private InvalidationListener remembered;

    FindMachineDialog(Window owner, FindMachineViewModel model) {
        this.model = model;
        initOwner(owner);
        setTitle("Find my machine");
        setResizable(true);
        setResultConverter(_ -> null);

        ButtonType useType = new ButtonType("Use this machine", ButtonBar.ButtonData.OK_DONE);
        ButtonType closeType = new ButtonType("Close", ButtonBar.ButtonData.CANCEL_CLOSE);
        getDialogPane().getButtonTypes().setAll(useType, closeType);
        Button use = (Button) getDialogPane().lookupButton(useType);
        ButtonBar.setButtonUniformSize(use, false);
        use.disableProperty().bind(selected.isNull());
        // Enter picks the chosen machine, and searches while none is chosen.
        use.defaultButtonProperty().bind(selected.isNotNull());
        search.defaultButtonProperty().bind(selected.isNull());
        use.addEventFilter(ActionEvent.ACTION, event -> {
            if (selected.get() == null || !model.pick(selected.get())) {
                // The dialog stays, and the line above the list says why.
                event.consume();
                scroll.setVvalue(0);
            } else {
                picked = true;
            }
        });
        choice.selectedToggleProperty().addListener((_, _, next) ->
                selected.set(next == null ? null : (FindMachineViewModel.Row) next.getUserData()));

        // Only watched, for whoever opened the dialog and gets the repeats of a held key after it.
        getDialogPane().addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                enter.pressed();
            }
        });
        getDialogPane().addEventFilter(KeyEvent.KEY_RELEASED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                enter.released();
            }
        });

        // A focused choice keeps Enter to itself. The first Enter chooses it, and only the next one confirms.
        rows.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER && event.getTarget() instanceof RadioButton focused) {
                if (focused.isSelected()) {
                    use.fire();
                } else {
                    focused.fire();
                }
                event.consume();
            }
        });

        VBox form = new VBox(16, rememberedPart(), searchPart(), addressPart());
        form.getStyleClass().add("export-form");
        scroll.setContent(form);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        ScrollAreas.keyboard(scroll, "Find my machine");
        scroll.setMinHeight(120);
        scroll.setPrefViewportHeight(560);
        scroll.setPrefWidth(WIDTH);
        getDialogPane().setContent(scroll);
        for (String sheet : List.of("main-window.css", "design-facts.css", "export.css",
                "find-machine.css")) {
            getDialogPane().getStylesheets().add(FindMachineDialog.class.getResource(sheet).toExternalForm());
        }
        setOnShown(_ -> Platform.runLater(search::requestFocus));
        setOnHidden(_ -> {
            model.close();
            model.memory().machineProperty().removeListener(remembered);
        });
    }

    /** Whether the person picked a machine and confirmed it. */
    boolean picked() {
        return picked;
    }

    /** Whether Enter closed the dialog, or was held when it closed. */
    boolean closedWithEnterDown() {
        return enter.isDown();
    }

    private Node rememberedPart() {
        Label name = text("");
        Label detail = text("", "hint");
        Label warning = warning();
        Button forget = new Button("Forget this machine");
        forget.setOnAction(_ -> {
            model.forget();
            search.requestFocus();
        });
        VBox part = new VBox(6, text("Your machine", "part-title"), name, detail, warning, forget);
        remembered = _ -> {
            name.setText(model.rememberedTitle());
            detail.setText(model.rememberedDetail());
            warning.setText(model.rememberedWarning());
            name.setAccessibleText(model.rememberedTitle() + ". " + model.rememberedWarning());
            boolean any = model.memory().machine() != null;
            part.setVisible(any);
            part.setManaged(any);
        };
        model.memory().machineProperty().addListener(remembered);
        remembered.invalidated(model.memory().machineProperty());
        return part;
    }

    private Node searchPart() {
        // Neither this button nor the one for an address is disabled while something runs, because a disabled button
        // hands its focus on, and the next Enter would press something else. The view model starts nothing twice.
        search.setOnAction(_ -> model.search());
        Button stop = new Button("Stop");
        stop.setOnAction(_ -> {
            model.cancel();
            search.requestFocus();
        });
        // Before the button hides, which would hand its focus on.
        model.busyProperty().addListener((_, _, busy) -> {
            if (!busy && stop.isFocused()) {
                search.requestFocus();
            }
        });
        showWhen(stop, model.busyProperty());
        ProgressBar bar = new ProgressBar();
        bar.progressProperty().bind(model.progressProperty());
        bar.setMaxWidth(Double.MAX_VALUE);
        bar.setAccessibleText("How far the search is");
        HBox.setHgrow(bar, Priority.ALWAYS);
        showWhen(bar, model.busyProperty());
        HBox row = new HBox(10, search, bar, stop);
        row.setAlignment(Pos.CENTER_LEFT);

        Label status = text("");
        status.textProperty().bind(model.statusProperty());
        showWhen(status, model.statusProperty().isNotEmpty());
        Label advice = text("", "hint");
        advice.textProperty().bind(model.adviceProperty());
        showWhen(advice, model.adviceProperty().isNotEmpty());

        showWhen(rows, Bindings.isNotEmpty(model.found()));
        rows.setAccessibleText("Machines that were found");
        model.found().addListener((ListChangeListener<FindMachineViewModel.Row>) _ -> showRows());
        showRows();
        // The first machine is chosen by the person, never by the program: two can look alike.
        return new VBox(8, text("Search your network", "part-title"),
                text("The machine has to be switched on and in the same network as this computer.", "hint"),
                row, status, rows, advice);
    }

    private Node addressPart() {
        address.setPromptText("192.168.1.50");
        address.setAccessibleText("Address of the machine");
        address.setPrefColumnCount(14);
        Button ask = new Button("Try this address");
        ask.disableProperty().bind(address.textProperty().isEmpty());
        ask.setOnAction(_ -> model.ask(address.getText()));
        // Enter in the field tries the address, and doesn't press the dialog's own button.
        address.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                model.ask(address.getText());
                event.consume();
            }
        });
        HBox row = new HBox(10, address, ask);
        row.setAlignment(Pos.CENTER_LEFT);
        return new VBox(8, text("Or type its address", "part-title"),
                text("The machine shows it in its settings for the wireless LAN. Where exactly differs between "
                        + "models. An address looks like 192.168.1.50.", "hint"), row);
    }

    /**
     * One choice for each machine. What is there already stays where it is, with the focus, while others arrive. The
     * program never chooses one: a choice of the person is only kept while the device is the same.
     */
    private void showRows() {
        FoundMachine chosen = selected.get() == null ? null : selected.get().machine();
        FoundMachine focused = choice.getToggles().stream().filter(toggle -> ((Node) toggle).isFocused()).findFirst()
                .map(toggle -> ((FindMachineViewModel.Row) toggle.getUserData()).machine()).orElse(null);
        List<FindMachineViewModel.Row> now = List.copyOf(model.found());
        for (var gone : shown.keySet().stream().filter(row -> !now.contains(row)).toList()) {
            Node node = shown.remove(gone);
            RadioButton button = (RadioButton) ((VBox) node).getChildren().getFirst();
            button.setSelected(false);
            button.setToggleGroup(null);
            rows.getChildren().remove(node);
        }
        for (int i = 0; i < now.size(); i++) {
            FindMachineViewModel.Row row = now.get(i);
            if (!shown.containsKey(row)) {
                shown.put(row, choiceFor(row));
                rows.getChildren().add(i, shown.get(row));
            }
        }
        // A row that was only told anew, such as with another title, keeps the choice and the focus.
        for (Toggle toggle : choice.getToggles()) {
            FoundMachine machine = ((FindMachineViewModel.Row) toggle.getUserData()).machine();
            if (machine.equals(chosen)) {
                toggle.setSelected(true);
            }
            if (machine.equals(focused) && !((Node) toggle).isFocused()) {
                ((Node) toggle).requestFocus();
            }
        }
    }

    /** The name to choose, with what tells it apart under it. */
    private Node choiceFor(FindMachineViewModel.Row row) {
        RadioButton button = new RadioButton(row.title());
        button.setMnemonicParsing(false);
        button.setAccessibleText(row.title() + ", " + row.detail() + ". " + row.warning());
        button.setUserData(row);
        button.setToggleGroup(choice);
        Label warning = warning();
        warning.setText(row.warning());
        VBox under = new VBox(4, text(row.detail(), "hint"), warning);
        under.getStyleClass().add("machine-facts");
        return new VBox(2, button, under);
    }

    private static Label warning() {
        Label warning = text("", "machine-warning");
        warning.managedProperty().bind(warning.textProperty().isNotEmpty());
        warning.visibleProperty().bind(warning.textProperty().isNotEmpty());
        return warning;
    }

    private static Label text(String content, String... styles) {
        Label label = ThreadViews.wrapped(content, styles);
        label.setMnemonicParsing(false);
        return label;
    }

    private static void showWhen(Node node, ObservableValue<Boolean> shown) {
        node.visibleProperty().bind(shown);
        node.managedProperty().bind(shown);
    }
}
