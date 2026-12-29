// SPDX-License-Identifier: GPL-3.0-only
// The color table and the distance formula are ported from pyembroidery (MIT). See NOTICE.md.
package io.github.cbartram.stitchwren.formats.pes;

import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.formats.DesignEncodingException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The 64 preset thread colors that PEC files refer to by number, starting at 1.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class PecPalette {
    private static final List<ThreadColor> THREADS = List.of(
            thread(0x0E1F7C, "Prussian Blue", "1"),
            thread(0x0A55A3, "Blue", "2"),
            thread(0x008777, "Teal Green", "3"),
            thread(0x4B6BAF, "Cornflower Blue", "4"),
            thread(0xED171F, "Red", "5"),
            thread(0xD15C00, "Reddish Brown", "6"),
            thread(0x913697, "Magenta", "7"),
            thread(0xE49ACB, "Light Lilac", "8"),
            thread(0x915FAC, "Lilac", "9"),
            thread(0x9ED67D, "Mint Green", "10"),
            thread(0xE8A900, "Deep Gold", "11"),
            thread(0xFEBA35, "Orange", "12"),
            thread(0xFFFF00, "Yellow", "13"),
            thread(0x70BC1F, "Lime Green", "14"),
            thread(0xBA9800, "Brass", "15"),
            thread(0xA8A8A8, "Silver", "16"),
            thread(0x7D6F00, "Russet Brown", "17"),
            thread(0xFFFFB3, "Cream Brown", "18"),
            thread(0x4F5556, "Pewter", "19"),
            thread(0x000000, "Black", "20"),
            thread(0x0B3D91, "Ultramarine", "21"),
            thread(0x770176, "Royal Purple", "22"),
            thread(0x293133, "Dark Gray", "23"),
            thread(0x2A1301, "Dark Brown", "24"),
            thread(0xF64A8A, "Deep Rose", "25"),
            thread(0xB27624, "Light Brown", "26"),
            thread(0xFCBBC5, "Salmon Pink", "27"),
            thread(0xFE370F, "Vermilion", "28"),
            thread(0xF0F0F0, "White", "29"),
            thread(0x6A1C8A, "Violet", "30"),
            thread(0xA8DDC4, "Seacrest", "31"),
            thread(0x2584BB, "Sky Blue", "32"),
            thread(0xFEB343, "Pumpkin", "33"),
            thread(0xFFF36B, "Cream Yellow", "34"),
            thread(0xD0A660, "Khaki", "35"),
            thread(0xD15400, "Clay Brown", "36"),
            thread(0x66BA49, "Leaf Green", "37"),
            thread(0x134A46, "Peacock Blue", "38"),
            thread(0x878787, "Gray", "39"),
            thread(0xD8CCC6, "Warm Gray", "40"),
            thread(0x435607, "Dark Olive", "41"),
            thread(0xFDD9DE, "Flesh Pink", "42"),
            thread(0xF993BC, "Pink", "43"),
            thread(0x003822, "Deep Green", "44"),
            thread(0xB2AFD4, "Lavender", "45"),
            thread(0x686AB0, "Wisteria Violet", "46"),
            thread(0xEFE3B9, "Beige", "47"),
            thread(0xF73866, "Carmine", "48"),
            thread(0xB54B64, "Amber Red", "49"),
            thread(0x132B1A, "Olive Green", "50"),
            thread(0xC70156, "Dark Fuchsia", "51"),
            thread(0xFE9E32, "Tangerine", "52"),
            thread(0xA8DEEB, "Light Blue", "53"),
            thread(0x00673E, "Emerald Green", "54"),
            thread(0x4E2990, "Purple", "55"),
            thread(0x2F7E20, "Moss Green", "56"),
            thread(0xFFCCCC, "Flesh Pink", "57"),
            thread(0xFFD911, "Harvest Gold", "58"),
            thread(0x095BA6, "Electric Blue", "59"),
            thread(0xF0F970, "Lemon Yellow", "60"),
            thread(0xE3F35B, "Fresh Green", "61"),
            thread(0xFF9900, "Orange", "62"),
            thread(0xFFF08D, "Cream Yellow", "63"),
            thread(0xFFC8C8, "Applique", "64"));

    /** All preset threads. The thread with number n is at position n - 1. */
    public static List<ThreadColor> threads() {
        return THREADS;
    }

    /** A stand in for the thread of a block when a file doesn't say which one it is. */
    public static ThreadColor placeholder(int block) {
        return THREADS.get(block % THREADS.size());
    }

    static Optional<ThreadColor> byNumber(int number) {
        return number >= 1 && number <= THREADS.size() ? Optional.of(THREADS.get(number - 1)) : Optional.empty();
    }

    /**
     * The preset that the machine shows for each thread of a design that is saved as PES.
     *
     * @param threads the thread of every block, in sewing order
     * @throws DesignEncodingException when there are more different threads than presets
     */
    public static Map<ThreadColor, ThreadColor> shownByMachine(List<ThreadColor> threads)
            throws DesignEncodingException {
        Map<ThreadColor, ThreadColor> shown = new HashMap<>();
        assign(threads).forEach((thread, number) -> shown.put(thread, THREADS.get(number - 1)));
        return shown;
    }

    /**
     * Picks a palette number for each distinct thread, so that two different threads never look like the same one
     * on the machine. A thread that is a preset by brand and number gets that one first, then a thread gets a preset of
     * exactly its color, and the rest are matched with the closest pairs first. A tie goes by what the thread is, never
     * by when it is sewn, so the order of sewing changes no thread.
     */
    static Map<ThreadColor, Integer> assign(List<ThreadColor> threads) throws DesignEncodingException {
        Set<ThreadColor> distinct = new LinkedHashSet<>(threads);
        if (distinct.size() > THREADS.size()) {
            throw new DesignEncodingException("The design uses " + distinct.size()
                    + " different threads, and a PES file can tell only " + THREADS.size() + " apart");
        }
        record Match(ThreadColor thread, int number, int rank, long distance) {
        }
        List<Match> matches = new ArrayList<>(distinct.size() * THREADS.size());
        for (ThreadColor thread : distinct) {
            for (int number = 1; number <= THREADS.size(); number++) {
                ThreadColor preset = THREADS.get(number - 1);
                matches.add(new Match(thread, number, rank(thread, preset), distance(thread, preset)));
            }
        }
        matches.sort(Comparator.comparingInt(Match::rank)
                .thenComparingLong(Match::distance)
                .thenComparing(Match::thread, Comparator.comparingInt(ThreadColor::rgb)
                        .thenComparing(ThreadColor::brand)
                        .thenComparing(ThreadColor::code)
                        .thenComparing(ThreadColor::name))
                .thenComparingInt(Match::number));
        Map<ThreadColor, Integer> assigned = new HashMap<>();
        boolean[] taken = new boolean[THREADS.size() + 1];
        for (Match match : matches) {
            if (!taken[match.number()] && !assigned.containsKey(match.thread())) {
                assigned.put(match.thread(), match.number());
                taken[match.number()] = true;
            }
        }
        return assigned;
    }

    /** How surely the preset is the thread: 0 by brand and number, 1 by the very color, 2 by likeness alone. */
    private static int rank(ThreadColor thread, ThreadColor preset) {
        if (thread.brand().equals(preset.brand()) && thread.code().equals(preset.code())) {
            return 0;
        }
        return thread.rgb() == preset.rgb() ? 1 : 2;
    }

    /** The "red mean" color difference, https://www.compuphase.com/cmetric.htm */
    private static long distance(ThreadColor a, ThreadColor b) {
        long redMean = Math.round((a.red() + b.red()) / 2.0);
        long r = a.red() - b.red();
        long g = a.green() - b.green();
        long bl = a.blue() - b.blue();
        return ((512 + redMean) * r * r >> 8) + 4 * g * g + ((767 - redMean) * bl * bl >> 8);
    }

    private static ThreadColor thread(int rgb, String name, String code) {
        return new ThreadColor(rgb, name, "Brother", code);
    }
}
