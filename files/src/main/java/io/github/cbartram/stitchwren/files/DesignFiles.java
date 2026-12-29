// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.rules.SafeNames;
import io.github.cbartram.stitchwren.engine.rules.ThreadBlocks;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.engine.validate.Fix;
import io.github.cbartram.stitchwren.engine.validate.LengthText;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import io.github.cbartram.stitchwren.engine.validate.Severity;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.DesignCodecs;
import io.github.cbartram.stitchwren.formats.DesignEncodingException;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Reads and writes designs on disk.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class DesignFiles {
    /** Many times more than a design with the most stitches a machine takes. */
    public static final long MAX_FILE_SIZE = 64L * 1024 * 1024;
    /** In 0.1 mm, what one record of a DST file can move along an axis. */
    private static final long LONGEST_DST_MOVE = 121;
    private static final int JUMPS_PER_DST_TRIM = 3;
    private static final int DST_HEADER_SIZE = 512;
    private static final int DST_RECORD_SIZE = 3;
    private static final int PEC_HEADER_SIZE = 512;
    private static final int PEC_PICTURE_SIZE = 6 * 38;

    /** A design and the bytes of the file that it was made from. */
    public record Loaded(DecodedDesign design, byte[] bytes) {
    }

    public static DecodedDesign read(Path file) throws IOException, DesignFormatException {
        return load(file).design();
    }

    /** Reads the file once, and keeps what was read. */
    public static Loaded load(Path file) throws IOException, DesignFormatException {
        DesignCodec codec = codecFor(file);
        if (Files.size(file) > MAX_FILE_SIZE) {
            throw new IOException(file + " is too large to be an embroidery design");
        }
        byte[] bytes = Files.readAllBytes(file);
        return new Loaded(codec.read(ByteBuffer.wrap(bytes)), bytes);
    }

    /**
     * Checks the plan, encodes it, and checks what the bytes really say, since a format may split long stitches into
     * more than the machine takes. Nothing is written when there is an error, and never half a file.
     *
     * @return what the check found
     * @throws IOException if the file couldn't be saved, with what happened in plain words
     */
    public static List<Finding> write(Path file, StitchPlan plan, DesignCodec codec, String name,
                                      MachineProfile machine) throws IOException {
        Encoded result = encode(plan, codec, name, machine, LengthText.MILLIMETERS);
        if (result.bytes() != null) {
            Path target = file.toAbsolutePath();
            SaveResult saved = SafeWrite.toExactly(Disk.system(), target.getParent(),
                    target.getFileName().toString(), result.bytes(),
                    SafeWrite.Agreement.ANY);
            switch (saved) {
                case SaveResult.Failed(String message) -> throw new IOException(message);
                case SaveResult.Unconfirmed(_, String message) -> throw new IOException(message);
                case SaveResult.Changed _ -> throw new IOException("Nothing was saved. " + target.getFileName()
                        + " changed while it was being saved.");
                case SaveResult.Saved _, SaveResult.Exists _ -> {
                }
            }
        }
        return result.findings();
    }

    /**
     * Checks and encodes a plan for saving it under a name.
     *
     * @param name a safe name without an extension, see {@link SafeNames}
     * @throws IOException if the encoded design isn't the plan, which is a fault of the program
     */
    public static Prepared prepare(StitchPlan plan, DesignCodec codec, String name, MachineProfile machine,
                                   LengthText lengths) throws IOException {
        if (SafeNames.check(name, machine).isPresent()) {
            throw new IllegalArgumentException("Not a safe file name: " + name);
        }
        Encoded result = encode(plan, codec, name, machine, lengths);
        return new Prepared(plan, codec, name, result.findings(), result.bytes());
    }

    /** Finds what {@link #write} would find, without writing anything. */
    public static List<Finding> check(StitchPlan plan, DesignCodec codec, String name, MachineProfile machine)
            throws IOException {
        return check(plan, codec, name, machine, LengthText.MILLIMETERS);
    }

    /** The same check, with lengths in the messages written as asked. */
    public static List<Finding> check(StitchPlan plan, DesignCodec codec, String name, MachineProfile machine,
                                      LengthText lengths) throws IOException {
        return encode(plan, codec, name, machine, lengths).findings();
    }

    /** @param bytes null when an error keeps the design from being written */
    private record Encoded(List<Finding> findings, byte[] bytes) {
    }

    private static Encoded encode(StitchPlan plan, DesignCodec codec, String name, MachineProfile machine,
                                  LengthText lengths) throws IOException {
        List<Finding> findings = new ArrayList<>(PlanValidator.validate(plan, machine, lengths));
        if (PlanValidator.hasErrors(findings)) {
            return new Encoded(findings, null);
        }
        byte[] encoded;
        try {
            encoded = codec.write(plan, new WriteOptions(name));
        } catch (DesignEncodingException e) {
            findings.add(formatLimit(plan, codec, name));
            return new Encoded(findings, null);
        }
        List<Finding> encodedFindings = PlanValidator.validate(readBack(codec, encoded, plan), machine, lengths);
        if (PlanValidator.hasErrors(encodedFindings)) {
            // Their fixes belong to the plan that was read back, not to this one.
            return new Encoded(encodedFindings.stream()
                    .map(finding -> new Finding(finding.severity(), finding.code(), finding.message()))
                    .toList(), null);
        }
        if (codec.extensions().contains("dst")) {
            dstCuts(plan).ifPresent(findings::add);
        }
        return new Encoded(findings, encoded);
    }

    /**
     * Warns of the places where a machine cuts the thread of a DST file although the plan has no trim there, between
     * two stitches of one thread color.
     */
    private static Optional<Finding> dstCuts(StitchPlan plan) {
        long extra = cuts(expectedDst(plan)) - cuts(plan.blocks().stream().map(block -> places(block.commands()))
                .toList());
        if (extra == 0) {
            return Optional.empty();
        }
        return Optional.of(new Finding(Severity.WARNING, "DST_CUTS", "A DST file has no trim of its own, so a "
                + "machine cuts the thread at a long move. With this file it cuts " + counted(extra, "extra time")
                + ", where the design has no trim."));
    }

    /** How many stretches between two stitches of a block have a cut in them. */
    private static long cuts(List<List<Place>> blocks) {
        long cuts = 0;
        for (List<Place> block : blocks) {
            boolean sewn = false;
            boolean cut = false;
            for (Place place : block) {
                if (place.kind() == Command.Trim.class) {
                    cut = sewn;
                } else if (place.kind() == Command.Stitch.class) {
                    cuts += cut ? 1 : 0;
                    cut = false;
                    sewn = true;
                }
            }
        }
        return cuts;
    }

    /** Offers to merge neighboring blocks only when the merged plan can be encoded. */
    private static Finding formatLimit(StitchPlan plan, DesignCodec codec, String name) {
        String type = "." + codec.extensions().iterator().next() + " file";
        String problem = String.format(Locale.ROOT, "A %s can't hold this design, so it can't be saved as one. "
                        + "It has %s and %s.", type, counted(plan.threadChanges(), "thread change"),
                counted(plan.blocks().stream().map(StitchBlock::thread).distinct().count(), "different thread"));
        StitchPlan merged = ThreadBlocks.mergeNeighbors(plan);
        if (merged.blocks().size() < plan.blocks().size()) {
            try {
                codec.write(merged, new WriteOptions(name));
                return new Finding(Severity.ERROR, "FORMAT_LIMIT",
                        problem + " Joining neighboring parts that use the same thread makes it fit. "
                                + "The machine then no longer stops between them.",
                        Optional.of(Fix.of(new Correction.JoinSameThread())));
            } catch (DesignEncodingException e) {
                return new Finding(Severity.ERROR, "FORMAT_LIMIT", problem);
            }
        }
        return new Finding(Severity.ERROR, "FORMAT_LIMIT", problem);
    }

    private static String counted(long count, String noun) {
        return String.format(Locale.ROOT, "%,d %s%s", count, noun, count == 1 ? "" : "s");
    }

    /**
     * Where to write a design so that its name is safe. A safe name stays as it is. A changed name never points at a
     * file that is already there.
     */
    public static Path safeTarget(Path wanted, MachineProfile machine) throws IOException {
        String base = baseName(wanted);
        if (SafeNames.check(base, machine).isEmpty()) {
            return wanted;
        }
        String extension = wanted.getFileName().toString().substring(base.length());
        List<String> taken = new ArrayList<>();
        Path folder = wanted.toAbsolutePath().getParent();
        if (Files.isDirectory(folder)) {
            try (Stream<Path> entries = Files.list(folder)) {
                entries.map(entry -> entry.getFileName().toString())
                        .filter(entry -> entry.toLowerCase(Locale.ROOT).endsWith(extension.toLowerCase(Locale.ROOT)))
                        .forEach(entry -> taken.add(entry.substring(0, entry.length() - extension.length())));
            }
        }
        return wanted.resolveSibling(SafeNames.clean(base, machine, taken) + extension);
    }

    /**
     * Reads the encoded design and compares it with the plan. A PES file has to give back every stitch, jump, trim and
     * thread change where it was, in the threads the machine shows for the plan's. A DST file holds no colors, splits
     * long moves and says trims with jumps, so it has to give back the blocks, every place where the needle goes down,
     * in order, with nothing but the parts of a long stitch between them, and every cut of the thread between the same
     * two of them. What the header tells the machine about the size has to be the size of the plan.
     */
    private static StitchPlan readBack(DesignCodec codec, byte[] encoded, StitchPlan plan) throws IOException {
        StitchPlan copy;
        try {
            copy = codec.read(ByteBuffer.wrap(encoded)).plan();
        } catch (DesignFormatException e) {
            throw new IOException("The encoded design can't be read back. Nothing was written.", e);
        }
        if (!sameDesign(codec, plan, copy) || !sameHeader(codec, plan, encoded)) {
            throw new IOException("The encoded design doesn't match the original. Nothing was written.");
        }
        return copy;
    }

    static boolean sameDesign(DesignCodec codec, StitchPlan plan, StitchPlan copy) throws IOException {
        if (copy.blocks().size() != plan.blocks().size()) {
            return false;
        }
        if (!codec.extensions().contains("pes")) {
            return sewnDst(copy).equals(expectedDst(plan));
        }
        Map<ThreadColor, ThreadColor> shown;
        try {
            shown = PecPalette.shownByMachine(plan.blocks().stream().map(StitchBlock::thread).toList());
        } catch (DesignEncodingException e) {
            throw new IOException("The threads of the design can't be compared. Nothing was written.", e);
        }
        for (int i = 0; i < plan.blocks().size(); i++) {
            StitchBlock wanted = plan.blocks().get(i);
            StitchBlock got = copy.blocks().get(i);
            if (!shown.get(wanted.thread()).equals(got.thread())
                    || !places(wanted.commands()).equals(places(got.commands()))) {
                return false;
            }
        }
        return true;
    }

    private record Place(Class<? extends Command> kind, long x, long y) {
    }

    private static List<Place> places(List<Command> commands) {
        return commands.stream().map(command -> switch (command) {
            case Command.Stitch(Point to) -> new Place(Command.Stitch.class, units(to.x()), units(to.y()));
            case Command.Jump(Point to) -> new Place(Command.Jump.class, units(to.x()), units(to.y()));
            case Command.Trim _ -> new Place(Command.Trim.class, 0, 0);
        }).toList();
    }

    /** The 0.1 mm steps that the files hold. */
    private static long units(double mm) {
        return Math.round(mm * 10);
    }

    /** What a DST file gave back, block by block: where the needle goes down, and where the thread is cut. */
    private static List<List<Place>> sewnDst(StitchPlan copy) {
        return copy.blocks().stream()
                .map(block -> places(block.commands()).stream()
                        .filter(place -> place.kind() != Command.Jump.class)
                        .toList())
                .toList();
    }

    /**
     * What a DST file has to give back for a plan. A long stitch is sewn in equal parts. The format has no trim of its
     * own: a run of three or more jumps after a stitch is one. A trim of the plan is written as three jumps, and a long
     * enough move without one makes such a run too.
     */
    private static List<List<Place>> expectedDst(StitchPlan plan) {
        List<List<Place>> blocks = new ArrayList<>();
        long x = 0;
        long y = 0;
        for (StitchBlock block : plan.blocks()) {
            List<Place> sewn = new ArrayList<>();
            boolean sewing = false;
            long jumps = 0;
            for (Place place : places(block.commands())) {
                if (place.kind() == Command.Trim.class) {
                    jumps += JUMPS_PER_DST_TRIM;
                    continue;
                }
                long dx = place.x() - x;
                long dy = place.y() - y;
                long parts = Math.max(1,
                        Math.ceilDiv(Math.max(Math.abs(dx), Math.abs(dy)), LONGEST_DST_MOVE));
                if (place.kind() == Command.Jump.class) {
                    jumps += parts;
                } else {
                    if (sewing && jumps >= JUMPS_PER_DST_TRIM) {
                        sewn.add(new Place(Command.Trim.class, 0, 0));
                    }
                    jumps = 0;
                    sewing = true;
                    for (long part = 1; part <= parts; part++) {
                        sewn.add(new Place(Command.Stitch.class, x + dx * part / parts, y + dy * part / parts));
                    }
                }
                x = place.x();
                y = place.y();
            }
            if (sewing && jumps >= JUMPS_PER_DST_TRIM) {
                sewn.add(new Place(Command.Trim.class, 0, 0));
            }
            blocks.add(sewn);
        }
        return blocks;
    }

    /**
     * Whether the sizes in the header are those of the plan. A PES file holds the width, the height and the length of
     * its stitch data in front of it. A DST file holds how far the design reaches from the hoop center, how many
     * records follow the header and how often the thread color changes.
     */
    static boolean sameHeader(DesignCodec codec, StitchPlan plan, byte[] encoded) {
        Bounds bounds = plan.bounds().orElseThrow();
        long minX = units(bounds.minX());
        long minY = units(bounds.minY());
        long maxX = units(bounds.maxX());
        long maxY = units(bounds.maxY());
        if (codec.extensions().contains("pes")) {
            ByteBuffer file = ByteBuffer.wrap(encoded).order(ByteOrder.LITTLE_ENDIAN);
            int pec = file.getInt(8);
            int block = pec + PEC_HEADER_SIZE;
            // The stitch data ends where the small pictures begin: one of the design and one for each block.
            int length = encoded.length - block - (plan.blocks().size() + 1) * PEC_PICTURE_SIZE;
            return (file.getInt(block + 2) & 0xFFFFFF) == length
                    && (file.getShort(block + 8) & 0xFFFF) == maxX - minX
                    && (file.getShort(block + 10) & 0xFFFF) == maxY - minY;
        }
        String header = new String(encoded, 0, DST_HEADER_SIZE, StandardCharsets.ISO_8859_1);
        int records = (encoded.length - DST_HEADER_SIZE) / DST_RECORD_SIZE;
        return header.contains(String.format(Locale.ROOT, "\rST:%7d\r", records))
                && header.contains(String.format(Locale.ROOT, "\rCO:%3d\r", plan.threadChanges()))
                && header.contains(extent("+X", Math.max(0, maxX))) && header.contains(extent("-X", Math.max(0, -minX)))
                // A DST file counts upward.
                && header.contains(extent("+Y", Math.max(0, -minY)))
                && header.contains(extent("-Y", Math.max(0, maxY)));
    }

    private static String extent(String key, long value) {
        return String.format(Locale.ROOT, "\r%s:%5d\r", key, value);
    }

    public static DesignCodec codecFor(Path file) throws IOException {
        String name = file.getFileName().toString();
        return DesignCodecs.forFileName(name)
                .orElseThrow(() -> new IOException("Don't know the file type of " + name + ". Use .pes or .dst"));
    }

    /** The file name without its extension. */
    public static String baseName(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot >= 0 ? name.substring(0, dot) : name;
    }
}
