// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import org.junit.jupiter.api.Test;

class MachineViewModelTest {
    @Test
    void theFieldLiesAroundTheHoopCenter() {
        MachineViewModel machines = new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID));

        Bounds field = machines.field();

        assertThat(field.center().x()).isZero();
        assertThat(field.width()).isEqualTo(machines.machine().fieldWidthMm());
        assertThat(field.height()).isEqualTo(machines.machine().fieldHeightMm());
    }

    @Test
    void showsLengthsInBothUnits() {
        assertThat(LengthUnit.MILLIMETERS.format(25.4, 100)).isEqualTo("25.4 × 100.0 mm");
        assertThat(LengthUnit.INCHES.format(25.4, 100)).isEqualTo("1.000 × 3.937 in");
    }
}
