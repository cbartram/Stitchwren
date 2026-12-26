// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.rules;

import static io.github.cbartram.stitchwren.engine.rules.TestPlans.MACHINE;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Severity;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;

class SafeNamesTest {
    @Test
    void acceptsASafeName() {
        assertThat(SafeNames.check("Rose_2-final", MACHINE)).isEmpty();
        assertThat(clean("Rose_2-final")).isEqualTo("Rose_2-final");
    }

    @Test
    void saysWhichNameIsSafeInstead() {
        Finding finding = SafeNames.check("Émilie's rose (1)", MACHINE).orElseThrow();

        assertThat(finding.severity()).isEqualTo(Severity.FIXED);
        assertThat(finding.message()).contains("\"Emilie_s_rose_1\"");
    }

    @Test
    void replacesAccentsSpacesEmojiAndOtherScripts() {
        assertThat(clean("Crème brûlée")).isEqualTo("Creme_brulee");
        assertThat(clean("Straße Ørsted Łódź")).isEqualTo("Strasse_Orsted_Lodz");
        assertThat(clean("Rose 🌹")).isEqualTo("Rose");
        assertThat(clean("Роза 2")).isEqualTo("2");
    }

    @Test
    void givesEmptyNamesAndDeviceNamesAUsableOne() {
        assertThat(clean("")).isEqualTo("design");
        assertThat(clean("薔薇 🌹")).isEqualTo("design");
        assertThat(clean("...")).isEqualTo("design");
        assertThat(clean("CON")).isEqualTo("CON_");
        assertThat(clean("lpt1")).isEqualTo("lpt1_");
        assertThat(SafeNames.check("aux", MACHINE)).isPresent();
    }

    @Test
    void shortensVeryLongNames() {
        assertThat(clean("a".repeat(300))).isEqualTo("a".repeat(StartingValues.LONGEST_NAME));
        assertThat(SafeNames.clean("a".repeat(300), MACHINE, List.of("A".repeat(StartingValues.LONGEST_NAME))))
                .isEqualTo("a".repeat(StartingValues.LONGEST_NAME - 2) + "_2");
    }

    @Test
    void avoidsNamesInUseWithoutRegardToCase() {
        assertThat(SafeNames.clean("Róse", MACHINE, List.of("rose", "ROSE_2"))).isEqualTo("Rose_3");
        assertThat(SafeNames.clean("Rose", MACHINE, List.of("Tulip"))).isEqualTo("Rose");
    }

    @Property
    void everyCleanedNameIsSafeAndStaysAsItIs(@ForAll String name) {
        String cleaned = clean(name);

        assertThat(SafeNames.check(cleaned, MACHINE)).isEmpty();
        assertThat(clean(cleaned)).isEqualTo(cleaned);
    }

    private static String clean(String name) {
        return SafeNames.clean(name, MACHINE, List.of());
    }
}
