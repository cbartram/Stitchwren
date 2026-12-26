// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.machine;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import tools.jackson.databind.json.JsonMapper;

/**
 * Loads the machine profiles that ship with the engine.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class MachineProfiles {
    public static final String DEFAULT_ID = "brother-se700";

    public static MachineProfile load(String id) {
        try (InputStream in = MachineProfiles.class.getResourceAsStream("/machines/" + id + ".json")) {
            if (in == null) {
                throw new IllegalArgumentException("Unknown machine: " + id);
            }
            return JsonMapper.shared().readValue(in, MachineProfile.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
