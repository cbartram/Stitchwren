// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.engine.validate.Severity;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.AccessibleRole;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;

/**
 * A row of tabs over the content of the open one. The tab key reaches the open tab, and the arrow keys, Home and End
 * open another one.
 */
final class SideTabs extends VBox {
    private static final String CHECK_MARK = "M1 9L3.5 6.5L6 9L12.5 2.5L15 5L6 14Z";
    private static final String DOTS = "M0 7H4V11H0ZM6 7H10V11H6ZM12 7H16V11H12Z";

    private final List<SideTab> tabs;
    private final List<ToggleButton> buttons = new ArrayList<>();
    private final StackPane content = new StackPane();
    private Runnable chosen = () -> { };

    SideTabs(List<SideTab> tabs, SideTab first) {
        this.tabs = List.copyOf(tabs);
        HBox row = new HBox();
        row.getStyleClass().add("side-tabs");
        for (SideTab tab : this.tabs) {
            ToggleButton button = new ToggleButton(tab.title());
            button.getStyleClass().add("side-tab");
            button.setAccessibleRole(AccessibleRole.TAB_ITEM);
            button.setMinWidth(0);
            button.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(button, Priority.ALWAYS);
            button.setOnAction(_ -> {
                open(tab);
                chosen.run();
            });
            button.addEventFilter(KeyEvent.KEY_PRESSED, event -> onKey(event, tab));
            tab.sign().addListener((_, _, sign) -> mark(button, tab, sign));
            mark(button, tab, tab.sign().get());
            buttons.add(button);
            row.getChildren().add(button);
            content.getChildren().add(tab.content());
        }
        VBox.setVgrow(content, Priority.ALWAYS);
        content.setMinHeight(0);
        getChildren().addAll(row, content);
        open(first);
    }

    /** Runs when the person picks a tab. */
    void onChosen(Runnable action) {
        chosen = action;
    }

    void open(SideTab tab) {
        for (int i = 0; i < tabs.size(); i++) {
            boolean open = tabs.get(i) == tab;
            buttons.get(i).setSelected(open);
            buttons.get(i).setFocusTraversable(open);
            tabs.get(i).content().setVisible(open);
            tabs.get(i).content().setManaged(open);
        }
    }

    private void onKey(KeyEvent event, SideTab tab) {
        if (event.isShortcutDown() || event.isAltDown()) {
            return;
        }
        KeyCode key = event.getCode();
        int index = tabs.indexOf(tab);
        int next;
        if (key == KeyCode.LEFT) {
            next = Math.max(0, index - 1);
        } else if (key == KeyCode.RIGHT) {
            next = Math.min(tabs.size() - 1, index + 1);
        } else if (key == KeyCode.HOME) {
            next = 0;
        } else if (key == KeyCode.END) {
            next = tabs.size() - 1;
        } else {
            return;
        }
        open(tabs.get(next));
        buttons.get(next).requestFocus();
        chosen.run();
        event.consume();
    }

    private static void mark(ToggleButton button, SideTab tab, SideTab.Sign sign) {
        if (sign == null) {
            button.setGraphic(null);
            button.setAccessibleText(tab.title());
            button.setTooltip(null);
            return;
        }
        SVGPath symbol;
        Severity worst = sign.worst();
        if (sign == SideTab.Sign.CHECKING) {
            symbol = new SVGPath();
            symbol.setContent(DOTS);
            symbol.getStyleClass().addAll("tab-sign", "checking");
        } else if (worst == null) {
            symbol = new SVGPath();
            symbol.setContent(CHECK_MARK);
            symbol.getStyleClass().addAll("finding-symbol", "tab-sign", "fine");
        } else {
            symbol = FindingList.symbol(worst);
            symbol.getStyleClass().addAll("tab-sign", switch (worst) {
                case ERROR -> "error";
                case WARNING -> "warning";
                case FIXED -> "hint-sign";
            });
        }
        button.setGraphic(symbol);
        button.setAccessibleText(tab.title() + ", " + sign.words());
        button.setTooltip(new Tooltip(sign.words()));
    }
}
