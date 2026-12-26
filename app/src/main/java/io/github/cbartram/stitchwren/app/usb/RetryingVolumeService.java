// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import java.io.IOException;
import java.util.List;

/** A service that can say that its list may lack a drive which a later look would find. */
interface RetryingVolumeService extends VolumeService {
    Listing listing() throws IOException;

    /**
     * @param drives   the drives that answered
     * @param complete false if something that is mounted couldn't be asked
     */
    record Listing(List<Volume> drives, boolean complete) {
    }
}
