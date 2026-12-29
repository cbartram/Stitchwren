// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.document.DesignObject;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

class ProjectFilesProperties {
    @Property(tries = 200)
    void savingAndOpeningGivesTheSameDocument(@ForAll("documents") Document document) throws Exception {
        Document back = ProjectFiles.decode(Projects.encoded(document));

        assertThat(back).isEqualTo(document);
        assertThat(back.lastId()).isEqualTo(document.lastId());
        for (int i = 0; i < document.objects().size(); i++) {
            ImportedDesign before = (ImportedDesign) document.objects().get(i);
            ImportedDesign after = (ImportedDesign) back.objects().get(i);
            assertThat(after.id()).isEqualTo(before.id());
            assertThat(Double.doubleToLongBits(after.transform().scale()))
                    .isEqualTo(Double.doubleToLongBits(before.transform().scale()));
        }
        assertThat(pes(back)).isEqualTo(pes(document));
    }

    @Property(tries = 1000)
    void aDamagedFileEndsInAMessage(@ForAll("damaged") byte[] content) {
        try {
            ProjectFiles.decode(content);
        } catch (DesignFormatException e) {
            assertThat(e.getMessage()).isNotBlank();
        }
        try {
            ProjectFiles.preview(content);
        } catch (DesignFormatException e) {
            assertThat(e.getMessage()).isNotBlank();
        }
    }

    /** The PES bytes, or why there are none. */
    private static Object pes(Document document) {
        try {
            byte[] bytes = new PesCodec().write(PlanChain.run(document).plan(), new WriteOptions("same"));
            return java.util.HexFormat.of().formatHex(bytes);
        } catch (Exception e) {
            return e.getMessage();
        }
    }

    @Provide
    Arbitrary<byte[]> damaged() {
        byte[] good = Projects.encoded(Projects.sample());
        Map<String, byte[]> entries = Projects.entries(good);
        byte[] json = entries.get("document.json");
        Arbitrary<byte[]> flipped = Combinators.combine(
                Arbitraries.integers().between(0, good.length - 1).list().ofMinSize(1).ofMaxSize(8),
                Arbitraries.integers().between(0, 255)).as((places, value) -> {
                    byte[] copy = good.clone();
                    places.forEach(place -> copy[place] = (byte) (int) value);
                    return copy;
                });
        Arbitrary<byte[]> cut = Arbitraries.integers().between(0, good.length - 1)
                .map(length -> java.util.Arrays.copyOf(good, length));
        // A whole ZIP whose description was changed, which gets past the checksums.
        Arbitrary<byte[]> described = Combinators.combine(
                Arbitraries.integers().between(0, json.length - 1),
                Arbitraries.of("", "0", "-1", "9999999999999999999999", "1e999", "NaN", "null", "true", "[]", "{}",
                        "\"", "\"x\"", "}", "]", ",")).as((place, text) -> {
                            String before = new String(json, java.nio.charset.StandardCharsets.UTF_8);
                            var changed = new java.util.LinkedHashMap<>(entries);
                            changed.put("document.json", (before.substring(0, place) + text
                                    + before.substring(place + 1)).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                            return Projects.zip(changed);
                        });
        return Arbitraries.oneOf(flipped, cut, described, Arbitraries.bytes().array(byte[].class).ofMaxSize(200));
    }

    @Provide
    Arbitrary<Document> documents() {
        Arbitrary<String> text = Arbitraries.strings().withCharRange('\u0000', '\uffff').ofMaxLength(20);
        Arbitrary<ThreadColor> thread = Combinators.combine(Arbitraries.integers().between(0, 0xFFFFFF), text, text,
                text).as(ThreadColor::new);
        Arbitrary<Transform> transform = Combinators.combine(
                Arbitraries.longs().between(-30_000, 30_000), Arbitraries.longs().between(-30_000, 30_000),
                Arbitraries.integers().between(0, 359_999), Arbitraries.of(true, false),
                Arbitraries.doubles().between(0.1, 10).ofScale(15)).as(Transform::new);
        Arbitrary<Correction> fix = Arbitraries.oneOf(
                Arbitraries.of(new Correction.RemoveEmptyParts(), new Correction.MergeShortStitches(),
                        new Correction.SplitLongStitches(), new Correction.JoinSameThread()),
                Combinators.combine(Arbitraries.doubles().between(10, 300).ofScale(12),
                                Arbitraries.doubles().between(10, 300).ofScale(12), Arbitraries.of(true, false))
                        .as(Correction.FitInField::new));
        record One(String name, String format, int parts, int seed, Transform transform,
                   Map<Integer, ThreadColor> threads) {
        }
        Arbitrary<One> object = Combinators.combine(text.filter(name -> !name.isEmpty()), Arbitraries.of("pes", "dst"),
                Arbitraries.integers().between(1, 4), Arbitraries.integers().between(0, 100), transform,
                Arbitraries.maps(Arbitraries.integers().between(0, 3), thread).ofMaxSize(3)).as(One::new);
        return Combinators.combine(object.list().ofMaxSize(4), fix.list().ofMaxSize(4),
                Arbitraries.integers().between(0, 1000), Arbitraries.of(true, false)).as((objects, fixes, gap, fewer) -> {
                    Document document = Document.EMPTY;
                    for (One one : objects) {
                        document = Projects.add(document, one.name(), one.format(),
                                Projects.design(one.format(), one.parts(), one.seed()));
                        ImportedDesign added = (ImportedDesign) document.objects().getLast();
                        Map<Integer, ThreadColor> threads = new HashMap<>(one.threads());
                        threads.keySet().removeIf(block -> block >= added.source().blocks().size());
                        document = document.with(added.withTransform(one.transform()).withThreads(threads));
                    }
                    // Numbers that aren't used anymore, and another order than the numbers.
                    List<DesignObject> turned = new ArrayList<>(document.objects());
                    java.util.Collections.reverse(turned);
                    if (!turned.isEmpty() && gap % 3 == 0) {
                        ObjectId gone = turned.removeFirst().id();
                        assertThat(gone).isNotNull();
                    }
                    return new Document(turned, fixes, fewer, document.lastId() + gap);
                });
    }
}
