// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import java.io.IOException;
import java.util.Optional;

/** Ejects only a drive that a fresh listing still shows. */
abstract class AbstractVolumeService implements VolumeService {
    @Override
    public final EjectResult eject(Volume volume) {
        try {
            Optional<Volume> now = drives().stream().filter(volume::isSameDrive).findFirst();
            if (now.isEmpty()) {
                return new EjectResult.Failed("The drive isn't there any more, so nothing was ejected.");
            }
            return ejectListed(now.get());
        } catch (ProgramTimeoutException e) {
            return new EjectResult.Failed("The drive didn't answer in time. Check that it is gone before you pull it "
                    + "out.");
        } catch (IOException e) {
            return new EjectResult.Failed("The computer couldn't eject the drive. Eject it with the system's own "
                    + "tools.");
        }
    }

    abstract EjectResult ejectListed(Volume volume) throws IOException;
}
