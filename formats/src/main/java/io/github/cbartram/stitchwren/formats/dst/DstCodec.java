// SPDX-License-Identifier: GPL-3.0-only
// The header layout and the way to write a trim are ported from pyembroidery (MIT). See NOTICE.md.
package io.github.cbartram.stitchwren.formats.dst;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.formats.ByteReader;
import io.github.cbartram.stitchwren.formats.ByteWriter;
import io.github.cbartram.stitchwren.formats.CommandCollector;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.DesignEncodingException;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import io.github.cbartram.stitchwren.formats.Labels;
import io.github.cbartram.stitchwren.formats.Units;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads and writes Tajima DST files.
 *
 * <p>DST has no thread colors and no trim command. Three or more jumps in a row stand for a trim, so a plain jump of
 * more than 24.2 mm also comes back with a trim in front of it.
 *
 * <p>A file normally closes with an end record. Without one it can't be told apart from a file that was cut off, so it
 * is only read when the stitch count in its header matches the records, and then with a warning.
 */
public final class DstCodec implements DesignCodec {
    private static final int HEADER_SIZE = 512;
    /** How far in units of 0.1 mm the jumps of a trim go to a side. */
    private static final int TRIM_WAY = 2;
    private static final int JUMPS_PER_TRIM = 3;
    private static final int MAX_BLOCKS = 1000;
    private static final String INCOMPLETE =
            "The design may be incomplete, because the file has no end mark. Check it before you sew.";
    private static final Pattern STITCH_COUNT = Pattern.compile("[\\r\\n]ST: *(\\d{1,9}) *[\\r\\n]");

    @Override
    public Set<String> extensions() {
        return Set.of("dst");
    }

    @Override
    public DecodedDesign read(ByteBuffer data) throws DesignFormatException {
        ByteReader in = new ByteReader(data);
        if (!in.hasRemaining(3) || !in.latin1(3).equals("LA:")) {
            throw new DesignFormatException("This isn't a DST file", 0);
        }
        in.seek(0);
        String header = in.latin1(HEADER_SIZE);
        String name = Labels.decode(header.substring(3, 3 + Labels.LENGTH));
        return new Decoder().decode(in, name, statedCount(header));
    }

    /** The number behind {@code ST:} in the header. */
    private static OptionalInt statedCount(String header) {
        Matcher matcher = STITCH_COUNT.matcher(header);
        return matcher.find() ? OptionalInt.of(Integer.parseInt(matcher.group(1))) : OptionalInt.empty();
    }

    @Override
    public byte[] write(StitchPlan plan, WriteOptions options) throws DesignEncodingException {
        Bounds bounds = plan.bounds()
                .orElseThrow(() -> new DesignEncodingException("The design has no stitches"));
        if (plan.blocks().size() > MAX_BLOCKS) {
            throw new DesignEncodingException("The design has " + plan.blocks().size()
                    + " parts, and a DST file holds at most " + MAX_BLOCKS);
        }
        Encoder encoder = new Encoder(Reach.of(plan));
        encoder.encode(plan.blocks());
        ByteWriter out = new ByteWriter();
        out.ascii("LA:" + Labels.encode(options.name()) + "\r");
        out.ascii(field("ST:%7d", encoder.records.size() / 3));
        out.ascii(field("CO:%3d", plan.threadChanges()));
        // Extents from the start position at the hoop center, with Y pointing up.
        out.ascii(field("+X:%5d", Math.max(0, Units.fromMm(bounds.maxX()))));
        out.ascii(field("-X:%5d", Math.max(0, -Units.fromMm(bounds.minX()))));
        out.ascii(field("+Y:%5d", Math.max(0, -Units.fromMm(bounds.minY()))));
        out.ascii(field("-Y:%5d", Math.max(0, Units.fromMm(bounds.maxY()))));
        out.ascii(signedField("AX", encoder.x)).ascii(signedField("AY", -encoder.y));
        out.ascii(signedField("MX", 0)).ascii(signedField("MY", 0)).ascii("PD:******\r").bytes(0x1A);
        out.fill(' ', HEADER_SIZE - out.size());
        return out.bytes(encoder.records.toByteArray()).toByteArray();
    }

    private static String field(String format, int value) {
        return String.format(Locale.ROOT, format, value) + "\r";
    }

    private static String signedField(String key, int value) {
        return field(key + ":" + (value < 0 ? "-" : "+") + "%5d", Math.abs(value));
    }

    /**
     * The area that the stitches and jumps go to, in units of 0.1 mm, and at least a trim's way around the start. The
     * check of the sewing field asks for this area, so the small jumps of a trim stay inside of it.
     */
    private record Reach(int minX, int minY, int maxX, int maxY) {
        private static Reach of(StitchPlan plan) throws DesignEncodingException {
            int minX = -TRIM_WAY;
            int minY = -TRIM_WAY;
            int maxX = TRIM_WAY;
            int maxY = TRIM_WAY;
            for (StitchBlock block : plan.blocks()) {
                for (Command command : block.commands()) {
                    Point to = switch (command) {
                        case Command.Stitch(Point at) -> at;
                        case Command.Jump(Point at) -> at;
                        case Command.Trim _ -> null;
                    };
                    if (to != null) {
                        minX = Math.min(minX, Units.fromMm(to.x()));
                        minY = Math.min(minY, Units.fromMm(to.y()));
                        maxX = Math.max(maxX, Units.fromMm(to.x()));
                        maxY = Math.max(maxY, Units.fromMm(to.y()));
                    }
                }
            }
            return new Reach(minX, minY, maxX, maxY);
        }
    }

    private static final class Encoder {
        private final ByteWriter records = new ByteWriter();
        private final Reach reach;
        private int x;
        private int y;

        private Encoder(Reach reach) {
            this.reach = reach;
        }

        private void encode(List<StitchBlock> blocks) throws DesignEncodingException {
            for (int i = 0; i < blocks.size(); i++) {
                if (i > 0) {
                    record(0, 0, DstRecord.COLOR_CHANGE);
                }
                for (Command command : blocks.get(i).commands()) {
                    switch (command) {
                        case Command.Stitch(Point to) -> moveTo(to, DstRecord.STITCH);
                        case Command.Jump(Point to) -> moveTo(to, DstRecord.JUMP);
                        case Command.Trim _ -> trim();
                    }
                }
            }
            record(0, 0, DstRecord.END);
        }

        /**
         * Three small jumps that end where they began, which a machine takes for a trim. They swing to both sides of
         * the needle. Along an axis where one side lies beyond the reach, they stay on the other one.
         */
        private void trim() {
            int[] across = swing(x, reach.minX(), reach.maxX());
            int[] down = swing(y, reach.minY(), reach.maxY());
            for (int i = 0; i < across.length; i++) {
                record(across[i], down[i], DstRecord.JUMP);
            }
        }

        private static int[] swing(int at, int min, int max) {
            int side = TRIM_WAY;
            if (at + side > max) {
                return new int[] {-side, side / 2, side / 2};
            }
            if (at - side < min) {
                return new int[] {side, -side / 2, -side / 2};
            }
            return new int[] {side, -2 * side, side};
        }

        /** Splits a move that is too long for one record into equal parts. */
        private void moveTo(Point to, int kind) throws DesignEncodingException {
            int startX = x;
            int startY = y;
            int dx = Units.fromMm(to.x()) - startX;
            int dy = Units.fromMm(to.y()) - startY;
            int parts = Math.max(1, Math.ceilDiv(Math.max(Math.abs(dx), Math.abs(dy)), DstRecord.MAX_MOVE));
            for (int part = 1; part <= parts; part++) {
                int nextX = startX + dx * part / parts;
                int nextY = startY + dy * part / parts;
                record(nextX - x, nextY - y, kind);
                x = nextX;
                y = nextY;
            }
        }

        private void record(int dx, int dy, int kind) {
            int record = DstRecord.encode(dx, dy, kind);
            records.bytes(record >> 16, record >> 8, record);
        }
    }

    private static final class Decoder {
        private final CommandCollector commands = new CommandCollector();
        private int offset;
        private long x;
        private long y;
        private int jumps;
        private long jumpStartX;
        private long jumpStartY;
        private boolean sewing;
        private boolean sequins;

        private DecodedDesign decode(ByteReader in, String name, OptionalInt statedCount)
                throws DesignFormatException {
            while (in.hasRemaining(3)) {
                offset = in.position();
                int record = in.u8() << 16 | in.u8() << 8 | in.u8();
                int kind = DstRecord.kind(record);
                if (kind != DstRecord.JUMP) {
                    finishJumps();
                }
                if (kind == DstRecord.END) {
                    return design(name, new ArrayList<>());
                }
                if (kind == DstRecord.COLOR_CHANGE) {
                    commands.startBlock(offset);
                    sewing = false;
                }
                sequins |= kind == DstRecord.SEQUIN_MODE;
                int dx = DstRecord.dx(record);
                int dy = DstRecord.dy(record);
                if (kind == DstRecord.STITCH) {
                    x += dx;
                    y += dy;
                    add(new Command.Stitch(position()));
                    sewing = true;
                } else if (kind == DstRecord.JUMP || dx != 0 || dy != 0) {
                    jump(dx, dy);
                }
            }
            return decodeWithoutEnd(in, name, statedCount);
        }

        /**
         * Accepts records that just stop, if they are whole and there are as many as the header says. Some programs
         * count the missing end record and some don't, so one less than the stated count matches too.
         */
        private DecodedDesign decodeWithoutEnd(ByteReader in, String name, OptionalInt statedCount)
                throws DesignFormatException {
            int length = in.size() - HEADER_SIZE;
            int records = length / 3;
            boolean matches = statedCount.isPresent()
                    && (records == statedCount.getAsInt() || records == statedCount.getAsInt() - 1);
            if (length % 3 != 0 || records == 0 || !matches) {
                throw new DesignFormatException("The file ends too early, so the design is incomplete", in.size());
            }
            finishJumps();
            return design(name, new ArrayList<>(List.of(INCOMPLETE)));
        }

        private void jump(int dx, int dy) {
            if (jumps == 0) {
                jumpStartX = x;
                jumpStartY = y;
            }
            jumps++;
            x += dx;
            y += dy;
        }

        /** Turns a run of jumps into one, with a trim in front when the run is long enough to mean that. */
        private void finishJumps() throws DesignFormatException {
            if (jumps >= JUMPS_PER_TRIM && sewing) {
                add(new Command.Trim());
                sewing = false;
            }
            if (jumps > 0 && (x != jumpStartX || y != jumpStartY)) {
                add(new Command.Jump(position()));
            }
            jumps = 0;
        }

        private void add(Command command) throws DesignFormatException {
            commands.add(command, offset);
        }

        private Point position() {
            return new Point(Units.toMm(x), Units.toMm(y));
        }

        private DecodedDesign design(String name, List<String> warnings) {
            List<List<Command>> blocks = commands.blocks();
            List<StitchBlock> result = new ArrayList<>(blocks.size());
            for (int i = 0; i < blocks.size(); i++) {
                result.add(new StitchBlock(PecPalette.placeholder(i), blocks.get(i)));
            }
            warnings.add("DST files hold no colors, so these are placeholders.");
            if (sequins) {
                warnings.add("The design has sequins, which were left out.");
            }
            return new DecodedDesign(new StitchPlan(result), name, warnings);
        }
    }
}
