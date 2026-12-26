// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.validate.Finding;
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
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Reads and writes designs on disk.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class DesignFiles {
    /** Many times more than a design with the most stitches a machine takes. */
    private static final long MAX_FILE_SIZE = 64L * 1024 * 1024;

    public static DecodedDesign read(Path file) throws IOException, DesignFormatException {
        DesignCodec codec = codecFor(file);
        if (Files.size(file) > MAX_FILE_SIZE) {
            throw new IOException(file + " is too large to be an embroidery design");
        }
        return codec.read(ByteBuffer.wrap(Files.readAllBytes(file)));
    }

    /**
     * Validates the plan, encodes it, and validates what the bytes really say, since a format may split long stitches
     * into more than the machine takes. Nothing is written when there is an error, and never half a file.
     *
     * @return what the validation found
     */
    public static List<Finding> write(Path file, StitchPlan plan, DesignCodec codec, String name,
                                      MachineProfile machine) throws IOException {
        List<Finding> findings = new ArrayList<>(PlanValidator.validate(plan, machine));
        if (PlanValidator.hasErrors(findings)) {
            return findings;
        }
        byte[] encoded;
        try {
            encoded = codec.write(plan, new WriteOptions(name));
        } catch (DesignEncodingException e) {
            findings.add(new Finding(Severity.ERROR, "FORMAT_LIMIT", e.getMessage() + "."));
            return findings;
        }
        List<Finding> encodedFindings = PlanValidator.validate(readBack(codec, encoded, plan), machine);
        if (PlanValidator.hasErrors(encodedFindings)) {
            return encodedFindings;
        }
        replace(file, encoded);
        return findings;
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
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
