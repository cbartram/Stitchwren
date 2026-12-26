// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import java.util.List;
import java.util.Set;

/** For a system on which drives can't be listed. */
final class NoVolumeService implements VolumeService {
    @Override
    public List<Volume> drives() {
        return List.of();
    }

    @Override
    public EjectResult eject(Volume volume) {
        return new EjectResult.Failed("Stitchwren can't eject drives on this system.");
    }

    @Override
    public Set<String> mounted() {
        return Set.of();
    }
}
