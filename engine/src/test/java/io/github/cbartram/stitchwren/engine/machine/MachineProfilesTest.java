// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.machine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MachineProfilesTest {
    @Test
    void loadsTheDefaultMachine() {
        MachineProfile profile = MachineProfiles.load(MachineProfiles.DEFAULT_ID);

        assertThat(profile.name()).isEqualTo("Brother SE700");
        assertThat(profile.fieldWidthMm()).isEqualTo(100);
        assertThat(profile.maxStitches()).isEqualTo(100_000);
        assertThat(profile.formats()).containsExactly("pes", "dst");
        assertThat(profile.safeFileName().matcher("T1_FLIP").matches()).isTrue();
        assertThat(profile.safeFileName().matcher("Émma 1").matches()).isFalse();
    }

    @Test
    void refusesAnUnknownMachine() {
        assertThatThrownBy(() -> MachineProfiles.load("nope")).hasMessageContaining("nope");
    }
}
