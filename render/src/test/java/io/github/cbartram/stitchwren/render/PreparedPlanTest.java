// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.render;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PreparedPlanTest {
    @Test
    void joinsStitchesUntilATrimOrAThreadChange() {
        PreparedPlan plan = new Designs(Designs.RED).run(0, 0, 1, 0, 2, 0).trim().jump(5, 0).run(5, 0, 6, 0)
                .change(Designs.BLUE).run(7, 0, 8, 1).prepare();

        assertThat(plan.count()).isEqualTo(4);
        assertThat(pieces(plan)).containsExactly("0.0,0.0 1.0,0.0 sewn", "1.0,0.0 2.0,0.0 sewn",
                "5.0,0.0 6.0,0.0 sewn", "7.0,0.0 8.0,1.0 sewn");
        assertThat(plan.rgb(2)).isEqualTo(Designs.RED);
        assertThat(plan.rgb(3)).isEqualTo(Designs.BLUE);
    }

    @Test
    void looseThreadRunsFromTheLastStitchToTheNextOne() {
        PreparedPlan plan = new Designs(Designs.RED).run(0, 0).jump(3, 3).jump(9, 0).run(10, 0, 11, 0).prepare();

        assertThat(pieces(plan)).containsExactly("0.0,0.0 10.0,0.0 loose", "10.0,0.0 11.0,0.0 sewn");
        assertThat(plan.continues(1)).isFalse();
        assertThat(new Designs(Designs.RED).run(0, 0, 1, 0).jump(5, 0).run(6, 0).prepare().continues(1)).isFalse();
    }

    @Test
    void knowsWhichPiecesContinue() {
        PreparedPlan plan = new Designs(Designs.RED).run(0, 0, 1, 0, 2, 0).change(Designs.BLUE).run(2, 0, 3, 0)
                .prepare();

        assertThat(plan.continues(0)).isFalse();
        assertThat(plan.continues(1)).isTrue();
        assertThat(plan.continues(2)).isFalse();
    }

    @Test
    void aPlanWithoutVisibleThreadIsEmpty() {
        assertThat(new Designs(Designs.RED).plan().blocks()).isEmpty();
        assertThat(new Designs(Designs.RED).prepare().chunks()).isZero();
        assertThat(new Designs(Designs.RED).run(1, 1).prepare().count()).isZero();
    }

    private static String[] pieces(PreparedPlan plan) {
        String[] pieces = new String[plan.count()];
        for (int i = 0; i < pieces.length; i++) {
            pieces[i] = plan.fromX(i) + "," + plan.fromY(i) + " " + plan.toX(i) + "," + plan.toY(i)
                    + (plan.loose(i) ? " loose" : " sewn");
        }
        return pieces;
    }
}
