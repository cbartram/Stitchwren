// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.recolor;

import static io.github.cbartram.stitchwren.app.recolor.TestPlans.groups;
import static io.github.cbartram.stitchwren.app.recolor.TestPlans.plan;
import static io.github.cbartram.stitchwren.app.recolor.TestPlans.thread;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.formats.DesignEncodingException;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import org.junit.jupiter.api.Test;

class ChartMatchTest {
    private final ThreadColor black = thread(0x000000, "1");
    private final ThreadColor nearlyBlack = thread(0x050505, "2");
    private final ThreadColor white = thread(0xFFFFFF, "3");

    private static StitchPlan matched(StitchPlan plan, ThreadChart chart) {
        ChartMatch match = ChartMatch.of(plan, chart).orElseThrow();
        return Recolor.NONE.swapped(plan, match.swaps()).apply(plan);
    }

    private static StitchPlan savedAsPes(StitchPlan plan) throws DesignEncodingException, DesignFormatException {
        return new PesCodec().read(ByteBuffer.wrap(new PesCodec().write(plan, new WriteOptions("t")))).plan();
    }

    /** Few colors, so that equal and nearly equal ones come up often. */
    @Provide
    Arbitrary<ThreadColor> threads() {
        return Combinators.combine(Arbitraries.of(0x000000, 0x010101, 0xED171F, 0xEE1820, 0xFFFFFF, 0x808080),
                        Arbitraries.of("A", "B"), Arbitraries.integers().between(1, 12))
                .as((rgb, brand, code) -> new ThreadColor(rgb, "T" + code, brand, String.valueOf(code)));
    }

    @Provide
    Arbitrary<List<ThreadColor>> designs() {
        return threads().list().ofMinSize(1).ofMaxSize(20);
    }

    @Provide
    Arbitrary<List<ThreadColor>> charts() {
        return Arbitraries.oneOf(threads().list().ofMinSize(1).ofMaxSize(30),
                Arbitraries.just(ThreadChart.brother().threads()));
    }

    @Property(tries = 300)
    void differentThreadsStayDifferentAndEqualOnesEqual(@ForAll("designs") List<ThreadColor> design,
            @ForAll("charts") List<ThreadColor> choices)
            throws DesignEncodingException, DesignFormatException {
        StitchPlan plan = plan(design);
        ThreadChart chart = new ThreadChart("Chart", choices);

        Optional<ChartMatch> match = ChartMatch.of(plan, chart);

        assertThat(match.isPresent()).isEqualTo(ChartMatch.different(plan).size() <= chart.threads().size());
        if (match.isPresent()) {
            StitchPlan changed = matched(plan, chart);
            assertThat(groups(changed)).isEqualTo(groups(plan));
            assertThat(changed.blocks()).extracting(StitchBlock::thread).allMatch(chart.threads()::contains);
            StitchPlan read = savedAsPes(changed);
            assertThat(read.blocks()).hasSameSizeAs(plan.blocks());
            assertThat(groups(read)).isEqualTo(groups(plan));
        }
    }

    @Property(tries = 100)
    void matchingAgainChangesNothing(@ForAll("designs") List<ThreadColor> design) {
        StitchPlan once = matched(plan(design), ThreadChart.brother());

        assertThat(matched(once, ThreadChart.brother())).isEqualTo(once);
    }

    @Test
    void theBrotherThreadsAreWhatTheMachineShows() throws Exception {
        StitchPlan changed = matched(plan(black, nearlyBlack, white), ThreadChart.brother());

        StitchPlan read = savedAsPes(changed);

        assertThat(read.blocks()).extracting(StitchBlock::thread)
                .containsExactlyElementsOf(changed.blocks().stream().map(StitchBlock::thread).toList());
    }

    @Test
    void saysWhichThreadWasTakenWhenTwoHaveTheSameClosestOne() {
        ThreadColor gray = thread(0x404040, "9");
        ChartMatch match = ChartMatch.of(plan(nearlyBlack, black, black),
                new ThreadChart("Chart", List.of(black, gray, white))).orElseThrow();

        ChartMatch.Row lost = match.rows().getFirst();
        ChartMatch.Row kept = match.rows().getLast();
        assertThat(kept.to()).isEqualTo(black);
        assertThat(kept.closest()).isEmpty();
        assertThat(kept.blocks()).containsExactly(1, 2);
        assertThat(lost.to()).isEqualTo(gray);
        assertThat(lost.closest()).contains(black);
    }

    @Test
    void aThreadInTheChartKeepsItselfAmongTwinsOfTheSameColor() {
        ThreadColor twin = thread(0x000000, "8");

        ChartMatch match = ChartMatch.of(plan(black), new ThreadChart("Chart", List.of(twin, black))).orElseThrow();

        assertThat(match.rows().getFirst().to()).isEqualTo(black);
    }

    @Test
    void refusesAChartWithTooFewThreadsAlsoWhenItRepeatsThem() {
        assertThat(ChartMatch.of(plan(black, white), new ThreadChart("Chart", List.of(black, black)))).isEmpty();
    }
}
