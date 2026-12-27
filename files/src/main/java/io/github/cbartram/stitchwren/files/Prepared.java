// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import java.nio.file.Path;
import java.util.List;

/**
 * A plan that was checked and encoded. What gets saved is exactly these bytes, so it is what was checked, even when
 * the design changes afterwards. When the check found an error there are no bytes, and nothing can be saved.
 */
public final class Prepared {
    private final StitchPlan plan;
    private final DesignCodec codec;
    private final String name;
    private final List<Finding> findings;
    private final byte[] bytes;

    Prepared(StitchPlan plan, DesignCodec codec, String name, List<Finding> findings, byte[] bytes) {
        this.plan = plan;
        this.codec = codec;
        this.name = name;
        this.findings = List.copyOf(findings);
        this.bytes = bytes;
    }

    public StitchPlan plan() {
        return plan;
    }

    public DesignCodec codec() {
        return codec;
    }

    /** The name of the file, without its extension. */
    public String name() {
        return name;
    }

    /** The name of the file, as the drive and the machine get it. */
    public String fileName() {
        return name + "." + codec.extensions().iterator().next();
    }

    public List<Finding> findings() {
        return findings;
    }

    public boolean canBeSaved() {
        return bytes != null && !PlanValidator.hasErrors(findings);
    }

    /**
     * The checked bytes, for a way out of the program other than {@link #save}, such as a machine in the network.
     *
     * @return a copy
     * @throws IllegalStateException if the check found an error
     */
    public byte[] checkedBytes() {
        if (!canBeSaved()) {
            throw new IllegalStateException("A design with an error is never sent");
        }
        return bytes.clone();
    }

    /**
     * Saves the file into a folder.
     *
     * @param replace whether a file with this name, in upper or lower case, may be replaced
     * @throws IllegalStateException if the check found an error
     */
    public SaveResult save(Disk disk, Path folder, boolean replace) {
        if (!canBeSaved()) {
            throw new IllegalStateException("A design with an error is never written");
        }
        return SafeWrite.into(disk, folder, fileName(), bytes, replace);
    }
}
