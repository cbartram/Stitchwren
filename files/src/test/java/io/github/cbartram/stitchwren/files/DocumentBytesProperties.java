// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import io.github.cbartram.stitchwren.engine.document.FileBytes;
import io.github.cbartram.stitchwren.engine.document.PlanChain;
import io.github.cbartram.stitchwren.engine.document.SourceFile;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.Correction;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.LengthText;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/** What a document writes, compared with what is written when the same changes are made to the plan itself. */
class DocumentBytesProperties {
    private static final SourceFile SOURCE =
            new SourceFile("a.pes", "pes", FileBytes.of(new byte[] {1}), List.of());

    private static final MachineProfile MACHINE = MachineProfiles.load(MachineProfiles.DEFAULT_ID);
    private static final ThreadColor CHOSEN = new ThreadColor(0x123456, "Chosen", "", "");

    @Property(tries = 500)
    void aDocumentWritesTheSameBytesAsTheFile(@ForAll("plans") StitchPlan plan, @ForAll boolean recolored)
            throws Exception {
        for (DesignCodec codec : List.of(new PesCodec(), new DstCodec())) {
            StitchPlan file = codec.read(ByteBuffer.wrap(codec.write(plan, new WriteOptions("Test")))).plan();
            Document document = Document.EMPTY.add(SOURCE, file);
            StitchPlan direct = file;
            if (recolored && !file.blocks().isEmpty()) {
                ImportedDesign design = (ImportedDesign) document.objects().getFirst();
                document = document.with(design.withThreads(Map.of(0, CHOSEN)));
                List<StitchBlock> blocks = new ArrayList<>(file.blocks());
                blocks.set(0, new StitchBlock(CHOSEN, blocks.getFirst().commands()));
                direct = new StitchPlan(blocks);
            }
            List<Correction> fixes = new ArrayList<>();
            for (int round = 0; round < 6; round++) {
                Finding next = DesignFiles.check(direct, codec, "Test", MACHINE).stream()
                        .filter(finding -> finding.fix().isPresent()).findFirst().orElse(null);
                if (next == null) {
                    break;
                }
                fixes.add(next.fix().orElseThrow().change());
                direct = next.fix().orElseThrow().apply(direct);
            }

            StitchPlan derived = PlanChain.run(document.withFixes(fixes)).plan();

            // Where a fix joins parts or makes a jump, the finishing adds locks and trims, and nothing is taken away.
            if (fixes.stream().anyMatch(fix -> fix instanceof Correction.JoinSameThread
                    || fix instanceof Correction.SplitLongStitches)) {
                Finishes.assertOnlyLocksAndTrims(direct, derived, false);
                continue;
            }
            assertThat(derived).isEqualTo(direct);
            Prepared expected = prepare(direct, codec);
            Prepared actual = prepare(derived, codec);
            assertThat(actual.findings()).isEqualTo(expected.findings());
            assertThat(actual.canBeSaved()).isEqualTo(expected.canBeSaved());
            if (actual.canBeSaved()) {
                assertThat(actual.checkedBytes()).isEqualTo(expected.checkedBytes());
            }
        }
    }

    private static Prepared prepare(StitchPlan plan, DesignCodec codec) throws Exception {
        return DesignFiles.prepare(plan, codec, "Test", MACHINE, LengthText.MILLIMETERS);
    }

    @Provide
    Arbitrary<StitchPlan> plans() {
        Arbitrary<Integer> at = Arbitraries.integers().between(-600, 600);
        Arbitrary<Command> command = Combinators.combine(Arbitraries.integers().between(0, 8), at, at)
                .as((kind, x, y) -> switch (kind) {
                    case 0 -> new Command.Trim();
                    case 1 -> new Command.Jump(new Point(x / 10.0, y / 10.0));
                    default -> new Command.Stitch(new Point(x / (kind < 5 ? 1000.0 : 10.0), y / 100.0));
                });
        Arbitrary<ThreadColor> thread = Arbitraries.of(new ThreadColor(0, "", "", ""),
                new ThreadColor(0xFF0000, "", "", ""));
        Arbitrary<StitchBlock> block = Combinators.combine(thread, command.list().ofMinSize(1).ofMaxSize(20))
                .as((color, commands) -> new StitchBlock(color, commands));
        return block.list().ofMinSize(1).ofMaxSize(4).map(StitchPlan::new).filter(plan -> plan.stitchCount() > 0);
    }
}
