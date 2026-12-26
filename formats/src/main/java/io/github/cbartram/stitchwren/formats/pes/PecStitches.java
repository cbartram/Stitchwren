// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats.pes;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.formats.ByteReader;
import io.github.cbartram.stitchwren.formats.ByteWriter;
import io.github.cbartram.stitchwren.formats.CommandCollector;
import io.github.cbartram.stitchwren.formats.DesignEncodingException;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import io.github.cbartram.stitchwren.formats.Units;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The stitch stream inside a PEC section: moves relative to the previous needle position, in units of 0.1 mm.
 *
 * <p>A move takes one byte per axis when it is short, or two bytes with flags. The trim flag means "cut, then move",
 * so a trim and the jump after it share one entry.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class PecStitches {
    private static final int LONG_FORM = 0x80;
    private static final int TRIM = 0x20;
    private static final int JUMP = 0x10;
    private static final int COLOR_CHANGE = 0xFE;
    private static final int COLOR_CHANGE_2 = 0xB0;
    private static final int END = 0xFF;
    private static final int MAX_MOVE = 2047;

    static void write(ByteWriter out, StitchPlan plan) throws DesignEncodingException {
        new Encoder(out).encode(plan.blocks());
    }

    /**
     * Reads up to and including the end marker.
     *
     * @return the commands of each block, always at least one block
     */
    static List<List<Command>> read(ByteReader in) throws DesignFormatException {
        CommandCollector commands = new CommandCollector();
        long x = 0;
        long y = 0;
        while (true) {
            int start = in.position();
            int first = in.u8();
            if (first == END) {
                return commands.blocks();
            }
            if (first == COLOR_CHANGE) {
                if (in.u8() != COLOR_CHANGE_2) {
                    throw new DesignFormatException("The stitch data is damaged", start);
                }
                in.u8();
                commands.startBlock(start);
                continue;
            }
            int dx = readAxis(in, first);
            int second = in.u8();
            int dy = readAxis(in, second);
            int flags = flags(first) | flags(second);
            x += dx;
            y += dy;
            Point to = new Point(Units.toMm(x), Units.toMm(y));
            if ((flags & TRIM) != 0) {
                commands.add(new Command.Trim(), start);
                if (dx != 0 || dy != 0) {
                    commands.add(new Command.Jump(to), start);
                }
            } else if ((flags & JUMP) != 0) {
                commands.add(new Command.Jump(to), start);
            } else {
                commands.add(new Command.Stitch(to), start);
            }
        }
    }

    private static int flags(int first) {
        return (first & LONG_FORM) == 0 ? 0 : first & (TRIM | JUMP);
    }

    private static int readAxis(ByteReader in, int first) throws DesignFormatException {
        if ((first & LONG_FORM) == 0) {
            return first < 0x40 ? first : first - 0x80;
        }
        int value = (first & 0x0F) << 8 | in.u8();
        return value < 0x800 ? value : value - 0x1000;
    }

    private static final class Encoder {
        private final ByteWriter out;
        private int x;
        private int y;

        private Encoder(ByteWriter out) {
            this.out = out;
        }

        private void encode(List<StitchBlock> blocks) throws DesignEncodingException {
            for (int i = 0; i < blocks.size(); i++) {
                if (i > 0) {
                    out.bytes(COLOR_CHANGE, COLOR_CHANGE_2, i % 2 == 1 ? 2 : 1);
                }
                encodeBlock(blocks.get(i).commands());
            }
            out.bytes(END);
        }

        private void encodeBlock(List<Command> commands) throws DesignEncodingException {
            boolean cut = false;
            for (Command command : commands) {
                switch (command) {
                    case Command.Trim _ -> {
                        if (cut) {
                            entry(0, 0, TRIM);
                        }
                        cut = true;
                    }
                    case Command.Jump(Point to) -> {
                        if (cut && !isHere(to)) {
                            moveTo(to, TRIM, JUMP);
                        } else {
                            if (cut) {
                                entry(0, 0, TRIM);
                            }
                            moveTo(to, JUMP, JUMP);
                        }
                        cut = false;
                    }
                    case Command.Stitch(Point to) -> {
                        if (cut) {
                            entry(0, 0, TRIM);
                        }
                        cut = false;
                        moveTo(to, 0, 0);
                    }
                }
            }
            if (cut) {
                entry(0, 0, TRIM);
            }
        }

        private boolean isHere(Point to) throws DesignEncodingException {
            return Units.fromMm(to.x()) == x && Units.fromMm(to.y()) == y;
        }

        /** Splits a move that is too long for one entry into equal parts. */
        private void moveTo(Point to, int firstFlags, int otherFlags) throws DesignEncodingException {
            int startX = x;
            int startY = y;
            int dx = Units.fromMm(to.x()) - startX;
            int dy = Units.fromMm(to.y()) - startY;
            int parts = Math.max(1, Math.ceilDiv(Math.max(Math.abs(dx), Math.abs(dy)), MAX_MOVE));
            for (int part = 1; part <= parts; part++) {
                int nextX = startX + dx * part / parts;
                int nextY = startY + dy * part / parts;
                entry(nextX - x, nextY - y, part == 1 ? firstFlags : otherFlags);
                x = nextX;
                y = nextY;
            }
        }

        private void entry(int dx, int dy, int flags) {
            axis(dx, flags);
            axis(dy, flags);
        }

        /** Like pyembroidery, leaves out the short form for the extremes -64 and 63. */
        private void axis(int value, int flags) {
            if (flags == 0 && value > -64 && value < 63) {
                out.bytes(value & 0x7F);
            } else {
                out.bytes(LONG_FORM | flags | value >> 8 & 0x0F, value & 0xFF);
            }
        }
    }
}
