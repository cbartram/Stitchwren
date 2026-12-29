// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.library.DesignFile;
import io.github.cbartram.stitchwren.app.library.Thumbnail;
import io.github.cbartram.stitchwren.app.library.ThumbnailLoader;
import io.github.cbartram.stitchwren.files.ProjectFiles;
import java.nio.file.Path;
import java.util.function.Consumer;
import javafx.event.Event;
import javafx.scene.control.Button;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextAlignment;

/**
 * The card of one design: its picture, or why it can't be opened, and its file name. Grids use it again for other
 * designs as they scroll.
 */
final class DesignTile extends VBox {
    /** The side of a picture on screen. */
    static final double PICTURE = 72;
    /** The picture, the name below it and the space around them. */
    static final double HEIGHT = PICTURE + 30;
    private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
    private static final PseudoClass BROKEN = PseudoClass.getPseudoClass("broken");
    private static final PseudoClass PROJECT = PseudoClass.getPseudoClass("project");

    private final ThumbnailLoader thumbnails;
    private final ImageView picture = new ImageView();
    private final Label reason = new Label();
    private final Label name = new Label();
    /** Says in words that a card is a project. */
    private final Label badge = new Label("Project");
    private final Tooltip tooltip = new Tooltip();
    private DesignFile design;
    private final Button addButton = new Button();
    private boolean adding;
    private boolean broken;
    private int pixels;
    private String why = "";
    private ThumbnailLoader.Request request;

    /** @param add adds the design of a file to what is open */
    DesignTile(ThumbnailLoader thumbnails, Consumer<Path> add) {
        this.thumbnails = thumbnails;
        addButton.setGraphic(Icons.of(Icons.PLUS));
        addButton.getStyleClass().add("add-tile");
        // Shift and Enter does the same with the keyboard.
        addButton.setFocusTraversable(false);
        addButton.setAccessibleText("Add to the hoop");
        addButton.setTooltip(new Tooltip("Add to the hoop (Shift+Enter)"));
        addButton.setOnAction(_ -> add.accept(design.file()));
        // Or two quick clicks would also open the design, in place of what it was added to.
        addButton.setOnMouseClicked(Event::consume);
        setOnDragDetected(event -> {
            if (design != null && !broken && !ProjectFiles.isProject(design.name())) {
                ClipboardContent content = new ClipboardContent();
                content.put(FileDrops.CARD, design.file().toString());
                Dragboard dragboard = startDragAndDrop(TransferMode.COPY);
                dragboard.setContent(content);
                if (picture.getImage() != null) {
                    dragboard.setDragView(picture.getImage(), 8, 8);
                }
                event.consume();
            }
        });
        getStyleClass().add("design-tile");
        setAccessibleRole(AccessibleRole.LIST_ITEM);
        setAlignment(Pos.TOP_CENTER);
        setMinWidth(0);
        picture.setFitWidth(PICTURE);
        picture.setFitHeight(PICTURE);
        reason.getStyleClass().add("broken-reason");
        reason.setWrapText(true);
        reason.setMinSize(PICTURE, PICTURE);
        reason.setMaxSize(PICTURE, PICTURE);
        reason.setAlignment(Pos.CENTER);
        reason.setTextAlignment(TextAlignment.CENTER);
        badge.getStyleClass().add("project-badge");
        badge.setMinWidth(USE_PREF_SIZE);
        StackPane.setAlignment(badge, Pos.BOTTOM_CENTER);
        StackPane.setAlignment(addButton, Pos.TOP_RIGHT);
        StackPane frame = new StackPane(picture, reason, badge, addButton);
        frame.getStyleClass().add("design-picture");
        frame.setMinSize(PICTURE, PICTURE);
        frame.setMaxSize(PICTURE, PICTURE);
        name.getStyleClass().add("design-name");
        name.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
        // One character instead of three dots leaves more of the name.
        name.setEllipsisString("\u2026");
        name.setMinWidth(0);
        getChildren().addAll(frame, name);
        Tooltip.install(this, tooltip);
    }

    DesignFile design() {
        return design;
    }

    /** Whether a design can be added now. */
    void offerAdding(boolean possible) {
        adding = possible;
        showAdding();
    }

    private void showAdding() {
        addButton.setVisible(adding && design != null && !broken && !ProjectFiles.isProject(design.name()));
        if (design != null) {
            describe(why);
        }
    }

    /** Looks again at a file that couldn't be shown for now. */
    void retry() {
        if (request != null) {
            request.retry();
        }
    }

    void select(boolean selected) {
        pseudoClassStateChanged(SELECTED, selected);
    }

    /**
     * @param next   the design to show, or null for an empty place
     * @param across the side of the picture in pixels of the screen
     */
    void show(DesignFile next, int across) {
        setVisible(next != null);
        if (next != null && next.equals(design) && across == pixels) {
            return;
        }
        if (request != null) {
            request.cancel();
            request = null;
        }
        design = next;
        broken = false;
        why = "";
        pixels = across;
        picture.setImage(null);
        reason.setText("");
        pseudoClassStateChanged(BROKEN, false);
        if (next == null) {
            showAdding();
            return;
        }
        boolean project = ProjectFiles.isProject(next.name());
        badge.setVisible(project);
        pseudoClassStateChanged(PROJECT, project);
        // The label says what a project is, so its ending makes room for the end of its own name.
        name.setText(project ? next.name().substring(0, next.name().lastIndexOf('.')) : next.name());
        showAdding();
        request = thumbnails.request(next, across, this::receive);
    }

    private void receive(Thumbnail thumbnail) {
        switch (thumbnail) {
            case Thumbnail.Picture(int width, int height, int[] argb) -> {
                WritableImage image = new WritableImage(width, height);
                image.getPixelWriter().setPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), argb, 0, width);
                picture.setImage(image);
                reason.setText("");
                pseudoClassStateChanged(BROKEN, false);
                broken = false;
                why = "";
                showAdding();
            }
            case Thumbnail.Broken(String why, _) -> {
                reason.setText(why);
                pseudoClassStateChanged(BROKEN, true);
                broken = true;
                this.why = why;
                showAdding();
            }
        }
    }

    private void describe(String why) {
        String said = ProjectFiles.isProject(design.name()) ? design.name() + ", project" : design.name();
        boolean offered = addButton.isVisible();
        tooltip.setText((why.isEmpty() ? design.name() : design.name() + "\n" + why) + "\n"
                + design.file().getParent()
                + (offered ? "\nDouble click to open it, or add it with + or Shift+Enter." : ""));
        String spoken = why.isEmpty() ? said : said + ". " + why;
        setAccessibleText(offered ? spoken + ". Shift and Enter adds it to the hoop." : spoken);
    }
}
