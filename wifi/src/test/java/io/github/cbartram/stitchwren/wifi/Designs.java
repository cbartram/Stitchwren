// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import io.github.cbartram.stitchwren.core.Command;
import io.github.cbartram.stitchwren.core.Point;
import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.engine.validate.LengthText;
import io.github.cbartram.stitchwren.files.DesignFiles;
import io.github.cbartram.stitchwren.files.Prepared;
import io.github.cbartram.stitchwren.formats.pes.PesCodec;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class Designs {
    /** A line of stitches, 2 mm apart at most, from one x to another. */
    static Prepared line(double from, double to) {
        List<Command> commands = new ArrayList<>();
        commands.add(new Command.Jump(new Point(from, 0)));
        for (double x = from; x <= to; x += 2) {
            commands.add(new Command.Stitch(new Point(x, 0)));
        }
        StitchPlan plan = new StitchPlan(List.of(new StitchBlock(new ThreadColor(0xed171f, "Red", "", ""), commands)));
        try {
            return DesignFiles.prepare(plan, new PesCodec(), "line", MachineProfiles.load(MachineProfiles.DEFAULT_ID),
                    LengthText.MILLIMETERS);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static Prepared good() {
        return line(-20, 20);
    }
}
