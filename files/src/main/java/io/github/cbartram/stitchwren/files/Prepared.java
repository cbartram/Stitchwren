// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.PlanValidator;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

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
        return save(disk, folder, replace, null);
    }

    /**
     * As {@link #save(Disk, Path, boolean)}, replacing only the file that the person saw when they agreed.
     *
     * @param seen the {@link ProjectFiles#digest digest} of that file, or null when it couldn't be read
     * @return {@link SaveResult.Exists} when the file is another one now
     */
    public SaveResult save(Disk disk, Path folder, boolean replace, String seen) {
        return save(disk, folder, replace, seen, null);
    }

    /**
     * As above, after a save to this file that couldn't be read back.
     *
     * @param lastWritten the {@link ProjectFiles#digest digest} of what that save wrote, or null
     */
    public SaveResult save(Disk disk, Path folder, boolean replace, String seen, String lastWritten) {
        if (!canBeSaved()) {
            throw new IllegalStateException("A design with an error is never saved");
        }
        SaveResult result = SafeWrite.into(disk, folder, fileName(), bytes, replace, there -> {
            boolean another = seen != null && there != null && !seen.equals(ProjectFiles.digest(there));
            return another ? Optional.of(new SaveResult.Changed(folder.resolve(fileName()))) : Optional.empty();
        }, lastWritten);
        if (result instanceof SaveResult.Changed(Path file)) {
            try {
                if (disk.kind(file) == Disk.Kind.FILE) {
                    return new SaveResult.Exists(file);
                }
            } catch (IOException e) {
                System.getLogger(Prepared.class.getName())
                        .log(System.Logger.Level.DEBUG, "Couldn't look at " + file, e);
            }
            return new SaveResult.Failed("Nothing was saved. " + file.getFileName()
                    + " changed while it was being saved. Save again.");
        }
        return result;
    }
}
