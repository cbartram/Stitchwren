// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats;

import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Finds the codec for a file.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class DesignCodecs {
    private static final List<DesignCodec> CODECS = List.of(new PesCodec(), new DstCodec());

    /** Looks at the extension only, in upper or lower case. */
    public static Optional<DesignCodec> forFileName(String fileName) {
        String extension = fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        return CODECS.stream().filter(codec -> codec.extensions().contains(extension)).findFirst();
    }
}
