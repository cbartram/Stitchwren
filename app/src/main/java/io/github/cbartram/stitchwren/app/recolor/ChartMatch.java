// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.recolor;

import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A suggestion to sew a design with the threads of a chart. Every different thread of the design gets a different
 * thread of the chart, so no two become one. The closest pairs are matched first, which means a thread that is in the
 * chart keeps itself.
 *
 * @param before the plan that the suggestion was made for
 * @param rows   one for each different thread, in the order of first use
 */
public record ChartMatch(StitchPlan before, List<Row> rows) {
    public ChartMatch {
        rows = List.copyOf(rows);
    }

    /**
     * What becomes of one thread.
     *
     * @param blocks  the blocks that are sewn with it, counted from 0
     * @param closest the thread of the chart that looks closest, when another thread of the design got it
     */
    public record Row(ThreadColor from, ThreadColor to, List<Integer> blocks, Optional<ThreadColor> closest) {
    }

    /**
     * @return the suggestion, or nothing when the chart has fewer threads than the design has different ones
     */
    public static Optional<ChartMatch> of(StitchPlan plan, ThreadChart chart) {
        List<ThreadColor> used = different(plan);
        List<ThreadColor> choices = chart.threads();
        if (used.size() > choices.size()) {
            return Optional.empty();
        }
        record Pair(int used, int choice, double difference, boolean same) {
        }
        List<Pair> pairs = new ArrayList<>(used.size() * choices.size());
        ThreadColor[] closest = new ThreadColor[used.size()];
        Comparator<Pair> order = Comparator.comparingDouble(Pair::difference)
                .thenComparing(Pair::same, Comparator.reverseOrder());
        for (int i = 0; i < used.size(); i++) {
            Pair best = null;
            for (int j = 0; j < choices.size(); j++) {
                Pair pair = new Pair(i, j, ColorDifference.between(used.get(i).rgb(), choices.get(j).rgb()),
                        used.get(i).equals(choices.get(j)));
                pairs.add(pair);
                if (best == null || order.compare(pair, best) < 0) {
                    best = pair;
                }
            }
            closest[i] = choices.get(best.choice());
        }
        pairs.sort(order);
        ThreadColor[] matched = new ThreadColor[used.size()];
        boolean[] taken = new boolean[choices.size()];
        for (Pair pair : pairs) {
            if (matched[pair.used()] == null && !taken[pair.choice()]) {
                matched[pair.used()] = choices.get(pair.choice());
                taken[pair.choice()] = true;
            }
        }
        List<ThreadColor> given = List.of(matched);
        List<Row> rows = new ArrayList<>(used.size());
        for (int i = 0; i < used.size(); i++) {
            ThreadColor from = used.get(i);
            ThreadColor to = matched[i];
            // A thread of the chart with the very same color is as close as the closest one.
            boolean lost = closest[i].rgb() != to.rgb() && given.contains(closest[i]);
            rows.add(new Row(from, to, blocksOf(plan, from), lost ? Optional.of(closest[i]) : Optional.empty()));
        }
        return Optional.of(new ChartMatch(plan, rows));
    }

    /** Whether applying it would give any block another thread. */
    public boolean changesAnything() {
        return rows.stream().anyMatch(row -> !row.from().equals(row.to()));
    }

    /** The different threads of a plan, in the order of first use. */
    public static List<ThreadColor> different(StitchPlan plan) {
        Set<ThreadColor> threads = plan.blocks().stream()
                .map(StitchBlock::thread)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        return List.copyOf(threads);
    }

    /** The new thread for each thread of the plan. */
    public Map<ThreadColor, ThreadColor> swaps() {
        Map<ThreadColor, ThreadColor> swaps = new HashMap<>();
        rows.forEach(row -> swaps.put(row.from(), row.to()));
        return swaps;
    }

    private static List<Integer> blocksOf(StitchPlan plan, ThreadColor thread) {
        List<Integer> blocks = new ArrayList<>();
        for (int i = 0; i < plan.blocks().size(); i++) {
            if (plan.blocks().get(i).thread().equals(thread)) {
                blocks.add(i);
            }
        }
        return List.copyOf(blocks);
    }
}
