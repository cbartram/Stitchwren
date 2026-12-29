// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import io.github.cbartram.stitchwren.app.model.DesignReader;
import io.github.cbartram.stitchwren.app.model.DesignViewModel;
import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.ObjectId;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.document.DesignObject;
import io.github.cbartram.stitchwren.formats.DecodedDesign;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Made up designs in a view model, without a display. */
final class TestDesigns {
    private TestDesigns() {
    }

    /** A filled rectangle in rows 0.5 mm apart, sewn around the middle of the hoop. */
    static StitchPlan block(double width, double height) {
        List<Command> commands = new ArrayList<>();
        commands.add(new Command.Jump(new Point(-width / 2, -height / 2)));
        for (int row = 0; row <= height * 2; row++) {
            double y = -height / 2 + row * 0.5;
            commands.add(new Command.Stitch(new Point(row % 2 == 0 ? -width / 2 : width / 2, y)));
            commands.add(new Command.Stitch(new Point(row % 2 == 0 ? width / 2 : -width / 2, y)));
        }
        return new StitchPlan(List.of(new StitchBlock(new ThreadColor(0x204060, "Blue", "", ""), commands)));
    }

    /** A view model that does everything at once, with these designs open, one file each. */
    static DesignViewModel open(StitchPlan... plans) {
        DesignReader reader = path -> {
            String name = path.getFileName().toString();
            int number = Integer.parseInt(name.substring(name.indexOf('-') + 1, name.indexOf('.')));
            // A plan of its own for each read, as from a file, so that only the layout holds it.
            return new DecodedDesign(new StitchPlan(plans[number].blocks()), "", List.of());
        };
        DesignViewModel designs = new DesignViewModel(reader, Runnable::run, Runnable::run);
        List<Path> files = files(plans.length);
        designs.open(files.getFirst());
        if (files.size() > 1) {
            designs.add(files.subList(1, files.size()));
        }
        designs.pickDesigns(List.of());
        return designs;
    }

    static List<Path> files(int count) {
        try {
            Path folder = Files.createTempDirectory("arrange");
            folder.toFile().deleteOnExit();
            List<Path> files = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                Path file = folder.resolve("design-" + i + ".pes");
                Files.writeString(file, "design " + i);
                file.toFile().deleteOnExit();
                files.add(file);
            }
            return files;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static List<ObjectId> ids(DesignViewModel designs) {
        return designs.documentProperty().get().objects().stream().map(DesignObject::id).toList();
    }
}
