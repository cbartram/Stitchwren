// SPDX-License-Identifier: GPL-3.0-only
// Ported from PesWriter.py in pyembroidery (MIT). See NOTICE.md.
package io.github.cbartram.stitchwren.formats.pes;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.formats.ByteWriter;
import io.github.cbartram.stitchwren.formats.DesignEncodingException;
import io.github.cbartram.stitchwren.formats.Units;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The design objects between the PES header and the PEC section: one CEmbOne with one CSewSeg.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class PesObjects {
    private static final int MAX_SEGMENT_POINTS = 0x7FFF;
    /** The page that the transform refers to. It belongs to the format, not to a machine. */
    private static final int PAGE_HOOP_WIDTH = 1300;
    private static final int PAGE_HOOP_HEIGHT = 1800;

    /** A run of stitches, or one jump from the last stitch to where the needle lands. */
    private record Segment(boolean jump, int color, List<int[]> points) {
    }

    static void write(ByteWriter out, StitchPlan plan, PecBounds bounds, Map<ThreadColor, Integer> colors)
            throws DesignEncodingException {
        List<Segment> segments = segments(plan, bounds, colors);
        if (segments.size() > 0xFFFF) {
            throw new DesignEncodingException("The design has too many separate parts for the full PES form");
        }
        out.u16(1).u16(1).u16(1).u16(0xFFFF).u16(0);
        string(out, "CEmbOne");
        writeHeader(out, bounds, segments.size());
        out.u16(0xFFFF).u16(0);
        string(out, "CSewSeg");
        writeSegments(out, segments);
        out.u16(0).u16(0);
    }

    private static void writeHeader(ByteWriter out, PecBounds bounds, int segmentCount) {
        out.fill(0, 16);
        out.f32(1).f32(0).f32(0).f32(1);
        out.f32(350 + (PAGE_HOOP_WIDTH - bounds.width()) / 2f);
        out.f32(100 + bounds.height() + (PAGE_HOOP_HEIGHT - bounds.height()) / 2f);
        out.u16(1).u16(0).u16(0).u16(bounds.width()).u16(bounds.height());
        out.fill(0, 8);
        out.u16(segmentCount);
    }

    private static void writeSegments(ByteWriter out, List<Segment> segments) {
        ByteWriter colorLog = new ByteWriter();
        int colorChanges = 0;
        int lastColor = -1;
        for (int i = 0; i < segments.size(); i++) {
            Segment segment = segments.get(i);
            if (i > 0) {
                out.u16(0x8003);
            }
            if (segment.color() != lastColor) {
                colorLog.u16(i).u16(segment.color());
                colorChanges++;
                lastColor = segment.color();
            }
            out.u16(segment.jump() ? 1 : 0).u16(segment.color()).u16(segment.points().size());
            for (int[] point : segment.points()) {
                out.u16(point[0]).u16(point[1]);
            }
        }
        out.u16(colorChanges).bytes(colorLog.toByteArray());
    }

    private static List<Segment> segments(StitchPlan plan, PecBounds bounds, Map<ThreadColor, Integer> colors)
            throws DesignEncodingException {
        List<Segment> segments = new ArrayList<>();
        int[] needle = relative(Point.ORIGIN, bounds);
        for (StitchBlock block : plan.blocks()) {
            int color = colors.get(block.thread());
            Segment current = null;
            for (Command command : block.commands()) {
                switch (command) {
                    case Command.Stitch(Point to) -> {
                        if (current == null || current.jump() || current.points().size() == MAX_SEGMENT_POINTS) {
                            current = new Segment(false, color, new ArrayList<>());
                            segments.add(current);
                        }
                        needle = relative(to, bounds);
                        current.points().add(needle);
                    }
                    case Command.Jump(Point to) -> {
                        if (current == null || !current.jump()) {
                            current = new Segment(true, color, new ArrayList<>(List.of(needle, needle)));
                            segments.add(current);
                        }
                        current.points().set(1, relative(to, bounds));
                    }
                    case Command.Trim _ -> current = null;
                }
            }
        }
        return segments;
    }

    /** Measures from the lower left corner of the design. */
    private static int[] relative(Point point, PecBounds bounds) throws DesignEncodingException {
        return new int[] {Units.fromMm(point.x()) - bounds.minX(), Units.fromMm(point.y()) - bounds.maxY()};
    }

    private static void string(ByteWriter out, String text) {
        out.u16(text.length()).ascii(text);
    }
}
