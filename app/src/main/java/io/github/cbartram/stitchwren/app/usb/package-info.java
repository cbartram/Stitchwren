// SPDX-License-Identifier: GPL-3.0-only

/**
 * Finds USB drives and ejects them, on a Mac with diskutil and on Windows with PowerShell. Start with
 * {@link io.github.cbartram.stitchwren.app.usb.VolumeService#forThisComputer()}.
 *
 * <p>Nothing here uses JavaFX. Calls block while a program runs, so they don't belong on the JavaFX thread, and
 * {@link io.github.cbartram.stitchwren.app.usb.VolumeWatcher} calls its listener on a background thread.
 */
package io.github.cbartram.stitchwren.app.usb;
