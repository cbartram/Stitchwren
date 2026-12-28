// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.files.Prepared;
import io.github.cbartram.stitchwren.wifi.SendProgress;
import io.github.cbartram.stitchwren.wifi.search.MachineSender;
import io.github.cbartram.stitchwren.wifi.search.RememberedMachine;

/**
 * The way a design gets to the remembered machine. The app uses {@link MachineSender}, and tests use a fake.
 */
@FunctionalInterface
public interface MachineSending {
    /** Blocks until it is done, and never tries twice. */
    MachineSender.Delivery send(RememberedMachine machine, Prepared design, SendProgress progress);
}
