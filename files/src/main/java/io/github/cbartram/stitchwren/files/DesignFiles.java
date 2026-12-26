// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.rules.SafeNames;
import io.github.cbartram.stitchwren.engine.rules.ThreadBlocks;
import io.github.cbartram.stitchwren.engine.validate.Finding;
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
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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

    public static DecodedDesign read(Path file) throws IOException, DesignFormatException {
        DesignCodec codec = codecFor(file);
        if (Files.size(file) > MAX_FILE_SIZE) {
            throw new IOException(file + " is too large to be an embroidery design");
        }
        return codec.read(ByteBuffer.wrap(Files.readAllBytes(file)));
    }

    /**
     * Checks the plan, encodes it, and checks what the bytes really say, since a format may split long stitches into
     * more than the machine takes. Nothing is written when there is an error, and never half a file.
     *
     * @return what the check found
     */
    public static List<Finding> write(Path file, StitchPlan plan, DesignCodec codec, String name,
                                      MachineProfile machine) throws IOException {
        Encoded result = encode(plan, codec, name, machine, LengthText.MILLIMETERS);
        if (result.bytes() != null) {
            replace(file, result.bytes());
        }
        return result.findings();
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
        return new Encoded(findings, encoded);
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
                        Optional.of(new Fix("Join parts with the same thread", ThreadBlocks::mergeNeighbors)));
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

    private static void replace(Path file, byte[] content) throws IOException {
        Path temporary = Files.createTempFile(file.toAbsolutePath().getParent(), "stitchwren", ".tmp");
        try {
            Files.write(temporary, content);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static StitchPlan readBack(DesignCodec codec, byte[] encoded, StitchPlan plan) throws IOException {
        try {
            StitchPlan copy = codec.read(ByteBuffer.wrap(encoded)).plan();
            if (copy.blocks().size() != plan.blocks().size() || copy.stitchCount() < plan.stitchCount()) {
                throw new IOException("The encoded design doesn't match the original. Nothing was written.");
            }
            return copy;
        } catch (DesignFormatException e) {
            throw new IOException("The encoded design can't be read back. Nothing was written.", e);
        }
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
