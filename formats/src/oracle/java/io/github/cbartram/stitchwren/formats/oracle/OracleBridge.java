// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats.oracle;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import io.github.cbartram.stitchwren.formats.DesignCodec;
import io.github.cbartram.stitchwren.formats.WriteOptions;
import io.github.cbartram.stitchwren.formats.dst.DstCodec;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import io.github.cbartram.stitchwren.formats.pes.PesForm;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The Java half of tools/oracle/oracle.py. It encodes every plan in "plans" into "java", and decodes every machine
 * file in "py" into "py-read".
 *
 * <p>A plan is text with one command per line: "B n" starts a block with palette thread n, "S x y" and "J x y" are
 * absolute positions in millimeters, and "T" is a trim.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class OracleBridge {
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Path encoded = Files.createDirectories(root.resolve("java"));
        for (Path file : files(root.resolve("plans"))) {
            StitchPlan plan = parse(Files.readAllLines(file));
            String name = baseName(file);
            WriteOptions options = new WriteOptions(name);
            Files.write(encoded.resolve(name + ".smallest.pes"), new PesCodec(PesForm.SMALLEST).write(plan, options));
            Files.write(encoded.resolve(name + ".full.pes"), new PesCodec(PesForm.FULL).write(plan, options));
            Files.write(encoded.resolve(name + ".dst"), new DstCodec().write(plan, options));
        }
        Path decoded = Files.createDirectories(root.resolve("py-read"));
        for (Path file : files(root.resolve("py"))) {
            String fileName = file.getFileName().toString();
            DesignCodec codec = fileName.endsWith(".dst") ? new DstCodec() : new PesCodec();
            DecodedDesign design = codec.read(ByteBuffer.wrap(Files.readAllBytes(file)));
            Files.write(decoded.resolve(fileName + ".plan"), format(design));
        }
    }

    private static List<Path> files(Path directory) throws IOException {
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            stream.forEach(files::add);
        }
        files.sort(null);
        return files;
    }

    private static String baseName(Path file) {
        String name = file.getFileName().toString();
        return name.substring(0, name.lastIndexOf('.'));
    }

    private static StitchPlan parse(List<String> lines) {
        List<StitchBlock> blocks = new ArrayList<>();
        int thread = 0;
        List<Command> commands = null;
        for (String line : lines) {
            String[] parts = line.split(" ");
            switch (parts[0]) {
                case "B" -> {
                    if (commands != null) {
                        blocks.add(new StitchBlock(PecPalette.threads().get(thread - 1), commands));
                    }
                    thread = Integer.parseInt(parts[1]);
                    commands = new ArrayList<>();
                }
                case "S" -> commands.add(new Command.Stitch(point(parts)));
                case "J" -> commands.add(new Command.Jump(point(parts)));
                case "T" -> commands.add(new Command.Trim());
                default -> throw new IllegalArgumentException(line);
            }
        }
        blocks.add(new StitchBlock(PecPalette.threads().get(thread - 1), commands));
        return new StitchPlan(blocks);
    }

    private static Point point(String[] parts) {
        return new Point(Double.parseDouble(parts[1]), Double.parseDouble(parts[2]));
    }

    private static List<String> format(DecodedDesign design) {
        List<String> lines = new ArrayList<>();
        design.warnings().forEach(warning -> lines.add("W " + warning));
        for (StitchBlock block : design.plan().blocks()) {
            lines.add("B " + block.thread().code());
            for (Command command : block.commands()) {
                lines.add(switch (command) {
                    case Command.Stitch(Point to) -> "S " + to.x() + " " + to.y();
                    case Command.Jump(Point to) -> "J " + to.x() + " " + to.y();
                    case Command.Trim _ -> "T";
                });
            }
        }
        return lines;
    }
}
