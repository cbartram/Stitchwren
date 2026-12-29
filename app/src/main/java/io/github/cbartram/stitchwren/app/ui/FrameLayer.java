// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.arrange.Arranger;
import io.github.cbartram.stitchwren.app.arrange.FrameBox;
import io.github.cbartram.stitchwren.app.hoop.HoopView;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.engine.arrange.Axis;
import io.github.cbartram.stitchwren.engine.arrange.Guide;
import io.github.cbartram.stitchwren.engine.arrange.Handle;
import java.util.ArrayList;
import java.util.List;
import javafx.css.PseudoClass;
import javafx.scene.Group;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.Shape;

/**
 * The frames of the picked designs, the handles and the lines that a drag snaps to. Every line has a light one below
 * it, so that it is seen on every thread. All keep their size on screen at any zoom.
 */
final class FrameLayer extends Group {
    private static final PseudoClass OUTSIDE = PseudoClass.getPseudoClass("outside");
    private static final double HANDLE = 10;

    /** The nodes of one frame, which are used again, so that a drag makes no new ones. */
    private static final class Frame extends Group {
        private final Polygon halo = styled(new Polygon(), "hoop-halo");
        private final Polygon line = styled(new Polygon(), "hoop-frame");
        private final Line stemHalo = styled(new Line(), "hoop-halo");
        private final Line stem = styled(new Line(), "hoop-frame");
        private final List<Shape> handles = new ArrayList<>();

        private Frame() {
            getChildren().addAll(halo, line, stemHalo, stem);
            for (Handle handle : Handle.values()) {
                Shape shape = handle == Handle.TURN ? new Circle(HANDLE / 2) : new Rectangle(HANDLE, HANDLE);
                handles.add(styled(shape, "hoop-handle"));
            }
            getChildren().addAll(handles);
        }
    }

    private final Group frames = new Group();
    private final Group guides = new Group();

    FrameLayer() {
        getChildren().addAll(guides, frames);
        setMouseTransparent(true);
        setManaged(false);
    }

    void show(List<Arranger.Framed> picked, boolean handles, List<Guide> snapped, HoopView view, double width,
              double height) {
        while (frames.getChildren().size() < picked.size()) {
            frames.getChildren().add(new Frame());
        }
        frames.getChildren().remove(picked.size(), frames.getChildren().size());
        for (int i = 0; i < picked.size(); i++) {
            place((Frame) frames.getChildren().get(i), picked.get(i), handles, view, width, height);
        }
        guides.getChildren().clear();
        for (Guide guide : snapped) {
            boolean upright = guide.axis() == Axis.X;
            double at = Math.floor((guide.atMm() - (upright ? view.centerX() : view.centerY())) * view.scale()
                    + (upright ? width : height) / 2) + 0.5;
            for (String style : new String[] {"hoop-halo", "hoop-guide"}) {
                guides.getChildren().add(styled(upright ? new Line(at, 0, at, height) : new Line(0, at, width, at),
                        style));
            }
        }
    }

    private static void place(Frame frame, Arranger.Framed picked, boolean handles, HoopView view, double width,
                              double height) {
        FrameBox box = picked.box();
        List<Double> corners = new ArrayList<>();
        for (Point corner : box.corners()) {
            corners.add((corner.x() - view.centerX()) * view.scale() + width / 2);
            corners.add((corner.y() - view.centerY()) * view.scale() + height / 2);
        }
        frame.halo.getPoints().setAll(corners);
        frame.line.getPoints().setAll(corners);
        frame.line.pseudoClassStateChanged(OUTSIDE, picked.outside());
        Handle[] all = Handle.values();
        for (int i = 0; i < all.length; i++) {
            Point at = box.at(all[i]);
            double x = (at.x() - view.centerX()) * view.scale() + width / 2;
            double y = (at.y() - view.centerY()) * view.scale() + height / 2;
            Shape shape = frame.handles.get(i);
            shape.setVisible(handles);
            if (shape instanceof Circle circle) {
                circle.setCenterX(x);
                circle.setCenterY(y);
                Point top = box.at(Handle.TOP);
                for (Line stem : new Line[] {frame.stemHalo, frame.stem}) {
                    stem.setStartX((top.x() - view.centerX()) * view.scale() + width / 2);
                    stem.setStartY((top.y() - view.centerY()) * view.scale() + height / 2);
                    stem.setEndX(x);
                    stem.setEndY(y);
                    stem.setVisible(handles);
                }
            } else if (shape instanceof Rectangle square) {
                square.setX(x - HANDLE / 2);
                square.setY(y - HANDLE / 2);
                square.setRotate(box.degrees());
            }
        }
    }

    private static <S extends Shape> S styled(S shape, String style) {
        shape.getStyleClass().add(style);
        return shape;
    }
}
