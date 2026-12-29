// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.arrange;

import io.github.cbartram.stitchwren.app.model.MachineViewModel;
import io.github.cbartram.stitchwren.app.model.Placement;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.Transform;
import io.github.cbartram.stitchwren.engine.arrange.Field;
import io.github.cbartram.stitchwren.engine.arrange.FreePlace;
import io.github.cbartram.stitchwren.engine.arrange.Outline;
import io.github.cbartram.stitchwren.engine.arrange.Placed;
import io.github.cbartram.stitchwren.engine.document.DesignObject;
import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.engine.document.ImportedDesign;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Puts an added design where there is room. It is made for one add. */
public final class FreePlacement implements Placement {
    private final Outlines outlines;
    private final MachineViewModel machines;
    private final Map<StitchPlan, Optional<Outline>> own = new IdentityHashMap<>();

    public FreePlacement(Outlines outlines, MachineViewModel machines) {
        this.outlines = outlines;
        this.machines = machines;
    }

    @Override
    public Transform place(Document before, StitchPlan design) {
        Optional<Outline> added = outline(design);
        if (added.isEmpty()) {
            return Transform.IDENTITY;
        }
        List<Placed> others = new ArrayList<>();
        for (DesignObject object : before.objects()) {
            StitchPlan source = switch (object) {
                case ImportedDesign imported -> imported.source();
            };
            Optional<Outline> known = outlines.arrangement().of(object.id()).map(Placed::outline);
            known.or(() -> outline(source))
                    .ifPresent(outline -> others.add(new Placed(outline, object.transform())));
        }
        return FreePlace.of(new Placed(added.get(), Transform.IDENTITY), others, Field.of(machines.machine()));
    }

    private Optional<Outline> outline(StitchPlan plan) {
        return own.computeIfAbsent(plan, Outline::of);
    }
}
