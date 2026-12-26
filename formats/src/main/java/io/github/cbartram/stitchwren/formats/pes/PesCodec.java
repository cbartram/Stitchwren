// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats.pes;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.formats.ByteReader;
import io.github.cbartram.stitchwren.formats.ByteWriter;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.DesignEncodingException;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import io.github.cbartram.stitchwren.formats.Labels;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Reads PES files of any version and writes version 1.
 *
 * <p>Every version holds the same PEC section, which is what the machine sews. The reader goes straight there, so
 * thread colors come back as the nearest of 64 presets, even from newer files that also store exact colors.
 */
public final class PesCodec implements DesignCodec {
    private static final int PEC_HEADER_SIZE = 512;
    /** From the start of the PEC section to the first stitch. */
    private static final int STITCHES_OFFSET = PEC_HEADER_SIZE + 16;
    /** One byte holds the number of blocks minus one, and FF means none. */
    private static final int MAX_BLOCKS = 255;
    private static final int NO_COLORS = 0xFF;

    private final PesForm form;

    public PesCodec() {
        this(PesForm.SMALLEST);
    }

    public PesCodec(PesForm form) {
        this.form = Objects.requireNonNull(form, "form");
    }

    @Override
    public Set<String> extensions() {
        return Set.of("pes");
    }

    @Override
    public DecodedDesign read(ByteBuffer data) throws DesignFormatException {
        ByteReader in = new ByteReader(data);
        long pec = findPec(in);
        in.seek(pec);
        if (!in.latin1(3).equals("LA:")) {
            throw new DesignFormatException("The part of the file that holds the stitches is damaged", pec);
        }
        String name = Labels.decode(in.latin1(Labels.LENGTH));
        in.seek(pec + 48);
        int lastColor = in.u8();
        int colorCount = lastColor == NO_COLORS ? 0 : lastColor + 1;
        int[] colors = new int[colorCount];
        for (int i = 0; i < colorCount; i++) {
            colors[i] = in.u8();
        }
        in.seek(pec + PEC_HEADER_SIZE + 2);
        long statedEnd = pec + PEC_HEADER_SIZE + in.u24();
        in.seek(pec + STITCHES_OFFSET);
        List<List<Command>> commands = PecStitches.read(in);

        List<String> warnings = new ArrayList<>();
        if (in.position() + 1 < statedEnd) {
            warnings.add("The stitches end earlier than the file says, so part of the design may be missing.");
        }
        return new DecodedDesign(new StitchPlan(blocks(commands, colors, warnings)), name, warnings);
    }

    private static long findPec(ByteReader in) throws DesignFormatException {
        String signature = in.hasRemaining(8) ? in.latin1(8) : "";
        if (signature.equals("#PEC0001")) {
            return 8;
        }
        if (!signature.startsWith("#PES")) {
            throw new DesignFormatException("This isn't a PES file", 0);
        }
        long pec = in.u32();
        if (pec < 12 || pec + STITCHES_OFFSET >= in.size()) {
            throw new DesignFormatException("The file is damaged or incomplete", 8);
        }
        return pec;
    }

    private static List<StitchBlock> blocks(List<List<Command>> commands, int[] colors, List<String> warnings) {
        int count = commands.size();
        if (count == colors.length + 1 && count > 1 && commands.getLast().isEmpty()) {
            count--;
        }
        if (count > colors.length) {
            warnings.add("The file names " + colors.length + " thread colors for " + count
                    + " color blocks. The others have placeholder colors.");
        } else if (count < colors.length) {
            warnings.add("The file names " + colors.length + " thread colors but uses only " + count + ".");
        }
        List<StitchBlock> blocks = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Optional<ThreadColor> thread = i < colors.length ? PecPalette.byNumber(colors[i]) : Optional.empty();
            if (i < colors.length && thread.isEmpty()) {
                warnings.add("Block " + (i + 1) + " has an unknown thread color, so it has a placeholder color.");
            }
            blocks.add(new StitchBlock(thread.orElse(PecPalette.placeholder(i)), commands.get(i)));
        }
        return blocks;
    }

    @Override
    public byte[] write(StitchPlan plan, WriteOptions options) throws DesignEncodingException {
        Bounds bounds = plan.bounds()
                .orElseThrow(() -> new DesignEncodingException("The design has no stitches"));
        if (plan.blocks().size() > MAX_BLOCKS) {
            throw new DesignEncodingException("The design has " + plan.blocks().size()
                    + " color blocks, and a PES file holds at most " + MAX_BLOCKS);
        }
        PecBounds pecBounds = PecBounds.of(bounds);
        Map<ThreadColor, Integer> colors =
                PecPalette.assign(plan.blocks().stream().map(StitchBlock::thread).toList());

        ByteWriter objects = new ByteWriter();
        switch (form) {
            case SMALLEST -> objects.fill(0, 10);
            case FULL -> PesObjects.write(objects, plan, pecBounds, colors);
        }
        ByteWriter out = new ByteWriter();
        out.ascii("#PES0001").u32(12 + objects.size()).bytes(objects.toByteArray());
        writePecHeader(out, options.name(), plan.blocks().stream().map(block -> colors.get(block.thread())).toList());
        writePecStitches(out, plan, pecBounds);
        out.bytes(PecThumbnail.draw(plan.blocks(), bounds));
        for (StitchBlock block : plan.blocks()) {
            out.bytes(PecThumbnail.draw(List.of(block), bounds));
        }
        return out.toByteArray();
    }

    private static void writePecHeader(ByteWriter out, String name, List<Integer> colors) {
        out.ascii("LA:").ascii(Labels.encode(name)).bytes('\r');
        out.fill(' ', 12).bytes(0xFF, 0x00, PecThumbnail.STRIDE, PecThumbnail.HEIGHT).fill(' ', 12);
        out.bytes(colors.size() - 1);
        colors.forEach(out::bytes);
        out.fill(' ', PEC_HEADER_SIZE - 49 - colors.size());
    }

    private static void writePecStitches(ByteWriter out, StitchPlan plan, PecBounds bounds)
            throws DesignEncodingException {
        ByteWriter stitches = new ByteWriter();
        PecStitches.write(stitches, plan);
        int length = STITCHES_OFFSET - PEC_HEADER_SIZE + stitches.size();
        if (length > 0xFFFFFF) {
            throw new DesignEncodingException("The design has too many stitches for a PES file");
        }
        out.bytes(0, 0).u24(length).bytes(0x31, 0xFF, 0xF0);
        out.u16(bounds.width()).u16(bounds.height()).u16(0x1E0).u16(0x1B0);
        out.bytes(stitches.toByteArray());
    }
}
