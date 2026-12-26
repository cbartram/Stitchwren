// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;

/**
 * The module rules from the implementation plan.
 */
@AnalyzeClasses(packages = ModuleRulesTest.ROOT, importOptions = ImportOption.DoNotIncludeTests.class)
class ModuleRulesTest {
    static final String ROOT = "io.github.cbartram.stitchwren";

    private static final String CORE = ROOT + ".core..";
    private static final String FORMATS = ROOT + ".formats..";
    private static final String ENGINE = ROOT + ".engine..";
    private static final String RENDER = ROOT + ".render..";
    private static final String FILES = ROOT + ".files..";
    private static final String[] PURE = {CORE, FORMATS, ENGINE, RENDER};

    @ArchTest
    static final ArchRule PURE_MODULES_NEVER_TOUCH_JAVAFX = noClasses().that().resideInAnyPackage(PURE)
            .should().dependOnClassesThat().resideInAnyPackage("javafx..", "com.sun.javafx..", "atlantafx..");

    @ArchTest
    static final ArchRule CORE_USES_NOTHING = classes().that().resideInAPackage(CORE)
            .should().onlyDependOnClassesThat().resideInAnyPackage(CORE, "java..", "lombok");

    @ArchTest
    static final ArchRule FORMATS_USES_CORE_ONLY = classes().that().resideInAPackage(FORMATS)
            .should().onlyDependOnClassesThat().resideInAnyPackage(FORMATS, CORE, "java..", "lombok");

    @ArchTest
    static final ArchRule ENGINE_USES_CORE_ONLY = classes().that().resideInAPackage(ENGINE)
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage(ENGINE, CORE, "java..", "lombok", "tools.jackson..",
                    "com.fasterxml.jackson.annotation..");

    @ArchTest
    static final ArchRule RENDER_USES_CORE_ONLY = classes().that().resideInAPackage(RENDER)
            .should().onlyDependOnClassesThat().resideInAnyPackage(RENDER, CORE, "java..", "lombok");

    @ArchTest
    static final ArchRule FILES_JOINS_THE_FORMATS_WITH_THE_ENGINE = classes().that().resideInAPackage(FILES)
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage(FILES, CORE, FORMATS, ENGINE, "java..", "lombok");

    @ArchTest
    static final ArchRule VIEW_MODELS_HOLD_NO_NODES = noClasses().that().resideInAPackage(ROOT + ".app.model..")
            .should().dependOnClassesThat()
            .resideInAnyPackage("javafx.application..", "javafx.scene..", "javafx.stage..", "atlantafx..");

    @ArchTest
    static final ArchRule PURE_MODULES_NEVER_USE_THE_NETWORK = noClasses().that().resideInAnyPackage(PURE)
            .should().dependOnClassesThat().resideInAnyPackage("java.net..", "javax.net..");

    @ArchTest
    static final ArchRule PURE_MODULES_NEVER_READ_THE_CLOCK = noClasses().that().resideInAnyPackage(PURE)
            .should().callMethod(System.class, "currentTimeMillis")
            .orShould().callMethod(System.class, "nanoTime")
            .orShould().callMethod(Instant.class, "now")
            .orShould().callMethod(LocalDate.class, "now")
            .orShould().callMethod(LocalDateTime.class, "now")
            .orShould().callMethod(ZonedDateTime.class, "now")
            .orShould().dependOnClassesThat().areAssignableTo(Clock.class);

    @ArchTest
    static final ArchRule PURE_MODULES_HAVE_NO_GLOBAL_STATE = fields().that()
            .areDeclaredInClassesThat().resideInAnyPackage(PURE).and().areStatic()
            .should().beFinal();
}
