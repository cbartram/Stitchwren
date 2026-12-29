// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.document.DesignObject;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.FileBytes;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.SourceFile;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

class ProjectArrangeTest {
    @Test
    void severalDesignsKeepTheirOrderTransformsAndCopies() throws Exception {
        Document document = Document.EMPTY;
        document = add(document, "a.pes", 7.3);
        document = add(document, "b.pes", 4.1);
        document = document.copy(new ObjectId(1))
                .withTransforms(Map.of(new ObjectId(3), new Transform(20_100, -5_300, 33_000, true, 1.3)))
                .moved(new ObjectId(3), 0);

        byte[] content = ProjectFiles.encode(document, new byte[0]);
        Document back = ProjectFiles.decode(content);

        assertThat(back).isEqualTo(document);
        assertThat(back.lastId()).isEqualTo(3);
        assertThat(back.objects()).extracting(DesignObject::id)
                .containsExactly(new ObjectId(3), new ObjectId(1), new ObjectId(2));
        assertThat(PlanChain.run(back).plan()).isEqualTo(PlanChain.run(document).plan());
        assertThat(sources(content)).hasSize(2);
        assertThat(((ImportedDesign) back.objects().get(0)).source())
                .isSameAs(((ImportedDesign) back.objects().get(1)).source());
    }

    @Test
    void aProjectWithEveryDesignTakenOutComesBack() throws Exception {
        Document empty = add(Document.EMPTY, "a.pes", 7.3).without(new ObjectId(1));

        Document back = ProjectFiles.decode(ProjectFiles.encode(empty, new byte[0]));

        assertThat(back.objects()).isEmpty();
        assertThat(back.lastId()).isEqualTo(1);
    }

    private static Document add(Document document, String name, double width) throws Exception {
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(PecPalette.threads().get(5), List.of(
                new Command.Stitch(new Point(0, 0)), new Command.Stitch(new Point(width, 2.3))))));
        byte[] bytes = new PesCodec().write(plan, new WriteOptions("design"));
        DecodedDesign read = new PesCodec().read(ByteBuffer.wrap(bytes));
        return document.add(new SourceFile(name, "pes", FileBytes.of(bytes), read.warnings()), read.plan());
    }

    private static List<String> sources(byte[] content) throws IOException {
        List<String> found = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (entry.getName().startsWith("sources/")) {
                    found.add(entry.getName());
                }
            }
        }
        return found;
    }
}
