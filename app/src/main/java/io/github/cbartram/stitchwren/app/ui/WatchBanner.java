// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel;
import io.github.cbartram.stitchwren.app.watch.WatchViewModel;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.List;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

/**
 * Says on the hoop that only a part of the design is shown, with the way back, and at a thread change which thread
 * comes next. It is one line, in the upper left corner, so that the button stays put while the numbers change. Where
 * there is little room the words are shorter, and the next thread is named beside the timeline instead, see
 * {@link #threadElsewhereProperty}.
 */
final class WatchBanner extends HBox {
    private final WatchViewModel watch;
    private final Label shows = new Label();
    private final Button all = new Button("Show all");
    private final Rectangle swatch = new Rectangle(14, 14);
    private final Label next = new Label();
    private final BooleanProperty threadElsewhere = new SimpleBooleanProperty(this, "threadElsewhere");

    /** @param back takes the focus when the button is used, because the banner then goes */
    WatchBanner(WatchViewModel watch, Runnable back) {
        this.watch = watch;
        getStyleClass().add("watch-banner");
        setSpacing(6);
        swatch.getStyleClass().add("watch-swatch");
        all.getStyleClass().add("small");
        all.setMinWidth(Region.USE_PREF_SIZE);
        shows.setMinWidth(0);
        next.setMinWidth(0);
        getChildren().addAll(all, shows, swatch, next);
        all.setOnAction(_ -> {
            back.run();
            watch.showAll();
        });
        // A press on the banner is none on the hoop.
        for (var type : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_DRAGGED, MouseEvent.MOUSE_RELEASED)) {
            addEventHandler(type, MouseEvent::consume);
        }
        setManaged(false);
        setVisible(false);
    }

    /** Whether there is a next thread that the banner has no room for. */
    BooleanProperty threadElsewhereProperty() {
        return threadElsewhere;
    }

    /**
     * Brings the words up to date.
     *
     * @param room how wide the banner may be
     * @return how wide it is
     */
    double update(double room) {
        boolean watching = watch.shown() < watch.stitches();
        setVisible(watching);
        if (!watching) {
            threadElsewhere.set(false);
            return 0;
        }
        ThreadColor thread = watch.order().nextThread(watch.shown()).orElse(null);
        showThread(thread != null);
        if (thread != null) {
            swatch.setFill(Color.rgb(thread.red(), thread.green(), thread.blue()));
            String number = ThreadViews.number(thread);
            next.setText("Next thread: " + DesignFactsViewModel.threadName(thread)
                    + (number.isEmpty() ? "" : ", " + number));
        }
        // Measured with the longest numbers, so that the form doesn't change while they count up.
        String longest = DesignFactsViewModel.stitches(watch.stitches());
        shows.setText("Shows " + longest.substring(0, longest.indexOf(' ')) + " of " + longest);
        applyCss();
        boolean elsewhere = thread != null && prefWidth(-1) > room;
        showThread(thread != null && !elsewhere);
        boolean shortly = prefWidth(-1) > room;
        shows.setText(shortly ? watch.showsShortly() : watch.shows());
        threadElsewhere.set(elsewhere);
        return Math.min(room, Math.ceil(prefWidth(-1)));
    }

    private void showThread(boolean shown) {
        for (var node : List.of(swatch, next)) {
            node.setVisible(shown);
            node.setManaged(shown);
        }
    }
}
