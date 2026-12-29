// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.app.model.DesignFactsViewModel;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Severity;
import java.util.ArrayList;
import java.util.List;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;

/**
 * The tab "Check": what the check of the design found, with the fixes, then the facts, the machine and the colors that
 * it shows differently. All of it scrolls together.
 */
final class CheckTab implements SideTab {
    private final ScrollPane content;
    private final ReadOnlyObjectWrapper<Sign> sign = new ReadOnlyObjectWrapper<>(this, "sign");
    private final DesignFactsViewModel model;
    private final DesignViewModel designs;
    private Runnable checked = () -> { };

    CheckTab(DesignViewModel designs, DesignFacts facts, RecolorSection recolor) {
        this.designs = designs;
        model = facts.model();
        VBox area = new VBox(facts.none(), facts.checks(), facts.facts(), facts.machine(), recolor.machine());
        area.getStyleClass().add("area");
        content = new ScrollPane(area);
        ScrollAreas.keyboard(content, "Check");
        ScrollAreas.followFocus(content);
        designs.designProperty().addListener(_ -> content.setVvalue(0));
        // The result of a check goes as soon as another one starts, and the status is the last thing that it sets.
        model.checkedPlanProperty().addListener(_ -> {
            if (model.checkedPlanProperty().get() == null) {
                showSign();
            }
        });
        model.checkStatusProperty().addListener((_, _, _) -> showSign());
        model.factsProperty().addListener(_ -> showSign());
        showSign();
    }

    @Override
    public String title() {
        return "Check";
    }

    @Override
    public Node content() {
        return content;
    }

    @Override
    public ReadOnlyObjectProperty<Sign> sign() {
        return sign.getReadOnlyProperty();
    }

    /** Runs each time that a check ends. */
    void onChecked(Runnable action) {
        checked = action;
    }

    /** Whether the check found an error or a warning. */
    boolean hasProblem() {
        Sign now = sign.get();
        return now != null && (now.worst() == Severity.ERROR || now.worst() == Severity.WARNING);
    }

    private void showSign() {
        if (model.factsProperty().get().isEmpty()) {
            sign.set(null);
            return;
        }
        StitchPlan result = model.checkedPlanProperty().get();
        if (result == null || result != designs.planProperty().get() || !designs.planIsCurrent()) {
            sign.set(Sign.CHECKING);
            return;
        }
        sign.set(signOf(model.findingsProperty().get()));
        checked.run();
    }

    static Sign signOf(List<Finding> findings) {
        if (findings.isEmpty()) {
            return new Sign(null, "no problems found");
        }
        List<String> words = new ArrayList<>();
        count(findings, Severity.ERROR, "error", words);
        count(findings, Severity.WARNING, "warning", words);
        count(findings, Severity.FIXED, "hint", words);
        Severity worst = findings.stream().map(Finding::severity).min(Severity::compareTo).orElseThrow();
        return new Sign(worst, String.join(" and ", words));
    }

    private static void count(List<Finding> findings, Severity severity, String word, List<String> words) {
        long count = findings.stream().filter(finding -> finding.severity() == severity).count();
        if (count > 0) {
            words.add(count + " " + word + (count == 1 ? "" : "s"));
        }
    }
}
