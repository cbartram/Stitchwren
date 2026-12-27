// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.wifi.search.RememberedMachine;
import java.io.IOException;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Properties;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

/**
 * The machine that the person picked, kept between starts. Reading it contacts nothing, and a damaged or edited file
 * gives no machine.
 */
public final class RememberedMachines {
    private static final String NAME = "machine";

    /** How an update that the program makes by itself ended. */
    enum Update {
        SAVED,
        UNSAVED,
        /** Another copy of the app forgot the machine or picked another one. That was taken over instead. */
        CHANGED_ELSEWHERE
    }

    private final SettingsStore store;
    private boolean behind;
    private final ReadOnlyObjectWrapper<RememberedMachine> machine = new ReadOnlyObjectWrapper<>(this, "machine");

    public RememberedMachines(SettingsStore store) {
        this.store = store;
        machine.set(load(store.load(NAME)).orElse(null));
    }

    /** Null when none was picked. */
    public ReadOnlyObjectProperty<RememberedMachine> machineProperty() {
        return machine.getReadOnlyProperty();
    }

    public RememberedMachine machine() {
        return machine.get();
    }

    /** @return false when it couldn't be saved, so that it is forgotten when the app closes */
    public boolean remember(RememberedMachine next) {
        machine.set(next);
        Properties values = new Properties();
        values.setProperty("address", next.address());
        values.setProperty("serial", next.serial());
        values.setProperty("name", next.name());
        values.setProperty("model", next.model());
        values.setProperty("certificate", next.fingerprint());
        next.fieldWidth().ifPresent(width -> values.setProperty("field.width", Double.toString(width)));
        next.fieldHeight().ifPresent(height -> values.setProperty("field.height", Double.toString(height)));
        return save(values);
    }

    /**
     * Writes what was learned about the remembered machine, only when the file still holds that machine. After a
     * failed save the file says nothing about other copies of the app, so it isn't asked.
     */
    Update update(RememberedMachine next) {
        RememberedMachine here = machine.get();
        if (store.folder().isPresent() && !behind) {
            RememberedMachine kept = load(store.load(NAME)).orElse(null);
            if (kept == null || here == null || !kept.serial().equals(here.serial())
                    || !kept.fingerprint().equals(here.fingerprint())) {
                machine.set(kept);
                return Update.CHANGED_ELSEWHERE;
            }
        }
        return remember(next) ? Update.SAVED : Update.UNSAVED;
    }

    /** @return false when the file couldn't be changed, so that the machine is back after the next start */
    public boolean forget() {
        machine.set(null);
        return save(new Properties());
    }

    private boolean save(Properties values) {
        try {
            store.save(NAME, values);
            behind = false;
            return true;
        } catch (IOException e) {
            behind = true;
            return false;
        }
    }

    private static Optional<RememberedMachine> load(Properties values) {
        String address = values.getProperty("address");
        String certificate = values.getProperty("certificate");
        if (address == null || certificate == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(new RememberedMachine(address, values.getProperty("serial", ""),
                    values.getProperty("name", ""), values.getProperty("model", ""), certificate,
                    length(values, "field.width"), length(values, "field.height")));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static OptionalDouble length(Properties values, String key) {
        try {
            double value = Double.parseDouble(values.getProperty(key, ""));
            return value > 0 && Double.isFinite(value) ? OptionalDouble.of(value) : OptionalDouble.empty();
        } catch (NumberFormatException e) {
            return OptionalDouble.empty();
        }
    }
}
