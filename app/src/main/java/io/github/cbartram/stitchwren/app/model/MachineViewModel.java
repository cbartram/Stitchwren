// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;

/**
 * The machine that designs are sewn on, and the unit that lengths are shown in.
 */
public final class MachineViewModel {
    private final ObjectProperty<MachineProfile> machine = new SimpleObjectProperty<>(this, "machine");
    private final ObjectProperty<LengthUnit> unit = new SimpleObjectProperty<>(this, "unit", LengthUnit.MILLIMETERS);

    public MachineViewModel(MachineProfile machine) {
        this.machine.set(machine);
    }

    public ObjectProperty<MachineProfile> machineProperty() {
        return machine;
    }

    public MachineProfile machine() {
        return machine.get();
    }

    public ObjectProperty<LengthUnit> unitProperty() {
        return unit;
    }

    public LengthUnit unit() {
        return unit.get();
    }

    /** The sewing field of the machine, around the hoop center. */
    public Bounds field() {
        double width = machine().fieldWidthMm();
        double height = machine().fieldHeightMm();
        return new Bounds(-width / 2, -height / 2, width / 2, height / 2);
    }
}
