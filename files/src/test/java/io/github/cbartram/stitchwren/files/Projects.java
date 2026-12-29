// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.FileBytes;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.document.SourceFile;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.DesignCodecs;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Documents and project files for the tests. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class Projects {
    /** The bytes of a design with this many parts, each of them a short line. */
    static byte[] design(String format, int parts, int seed) {
        List<StitchBlock> blocks = new ArrayList<>();
        for (int part = 0; part < parts; part++) {
            double x = seed % 40 - 20 + 0.1 * part;
            blocks.add(new StitchBlock(PecPalette.threads().get(1 + (seed + part) % 60),
                    List.of(new Command.Jump(new Point(x, 0)), new Command.Stitch(new Point(x, 0)),
                            new Command.Stitch(new Point(x + 1.3, 2 + part % 5)))));
        }
        try {
            return DesignCodecs.forFileName("a." + format).orElseThrow()
                    .write(new StitchPlan(blocks), new WriteOptions("test"));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** A document with one more design, read the way the app reads it. */
    static Document add(Document document, String name, String format, byte[] bytes) {
        try {
            DesignCodec codec = DesignCodecs.forFileName("a." + format).orElseThrow();
            DecodedDesign design = codec.read(ByteBuffer.wrap(bytes));
            return document.add(new SourceFile(name, format, FileBytes.of(bytes), design.warnings()), design.plan());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Two designs, one of them turned and recolored, with two fixes. */
    static Document sample() {
        Document document = add(Document.EMPTY, "Rosé 🌹.pes", "pes", design("pes", 3, 1));
        document = add(document, "leaf.dst", "dst", design("dst", 2, 7));
        ImportedDesign rose = (ImportedDesign) document.objects().getFirst();
        document = document.with(rose.withTransform(new Transform(12_345, -6_000, 33_333, true, 1.2345678901234567))
                .withThreads(Map.of(1, new ThreadColor(0x12AB0F, "Moss \"green\"", "Own list", "A-7"))));
        return document.withFixes(List.of(new Correction.FitInField(100, 100, true),
                new Correction.MergeShortStitches()));
    }

    static byte[] encoded(Document document) {
        try {
            return ProjectFiles.encode(document, new byte[] {1, 2, 3});
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static Map<String, byte[]> entries(byte[] zip) {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                entries.put(entry.getName(), in.readAllBytes());
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return entries;
    }

    static byte[] zip(Map<String, byte[]> entries) {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                out.putNextEntry(new ZipEntry(entry.getKey()));
                out.write(entry.getValue());
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return bytes.toByteArray();
    }
}
