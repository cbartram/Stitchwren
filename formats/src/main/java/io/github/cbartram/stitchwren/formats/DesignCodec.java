// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats;

import io.github.cbartram.stitchwren.core.StitchPlan;
import java.nio.ByteBuffer;
import java.util.Set;

/**
 * Reads and writes one embroidery file format.
 */
public interface DesignCodec {
    /** File extensions in lower case, without the dot. */
    Set<String> extensions();

    /**
     * Reads a design from the remaining bytes of a buffer. The buffer's position doesn't change.
     *
     * @throws DesignFormatException when the data can't be trusted to describe a complete design
     */
    DecodedDesign read(ByteBuffer data) throws DesignFormatException;

    /**
     * Encodes exactly what the plan says. Checking the plan against a machine is the caller's job.
     *
     * @throws DesignEncodingException when the format can't hold the plan
     */
    byte[] write(StitchPlan plan, WriteOptions options) throws DesignEncodingException;
}
