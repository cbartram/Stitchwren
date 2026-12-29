// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app;

import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.belongToAnyOf;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.net.URI;
import java.net.URL;
import java.nio.channels.DatagramChannel;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.Set;
import javax.imageio.ImageIO;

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
    private static final String WIFI = ROOT + ".wifi..";
    private static final String WIFI_CLIENT = ROOT + ".wifi.MachineClient";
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
            .resideInAnyPackage(FILES, CORE, FORMATS, ENGINE, "java..", "lombok", "tools.jackson..");

    /** A URL and a URI only name something, such as a file of the program, until what they name is opened. */
    @ArchTest
    static final ArchRule ONLY_WIFI_USES_THE_NETWORK = noClasses().that().resideOutsideOfPackage(WIFI)
            .should().dependOnClassesThat(resideInAnyPackage("java.net..", "javax.net..", "javax.naming..")
                    .and(not(belongToAnyOf(URI.class, URL.class))))
            .orShould().dependOnClassesThat().belongToAnyOf(SocketChannel.class, ServerSocketChannel.class,
                    DatagramChannel.class)
            .orShould().accessTargetWhere(opensAnAddress());

    @ArchTest
    static final ArchRule WIFI_JOINS_THE_FILES_WITH_A_MACHINE = classes().that().resideInAPackage(WIFI)
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage(WIFI, FILES, ENGINE, CORE, "java..", "javax.net..", "javax.security..", "lombok",
                    "tools.jackson..");

    /** The app sends through MachineSender, which makes sure that the remembered machine gets the design. */
    @ArchTest
    static final ArchRule APP_SENDS_ONLY_TO_THE_REMEMBERED_MACHINE = noClasses().that()
            .resideInAPackage(ROOT + ".app..")
            .should().callMethodWhere(describe("sends to an address",
                    call -> call.getTargetOwner().getName().equals(WIFI_CLIENT) && call.getName().equals("send")));

    @ArchTest
    static final ArchRule VIEW_MODELS_HOLD_NO_NODES = noClasses().that()
            .resideInAnyPackage(ROOT + ".app.model..", ROOT + ".app.print..")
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

    /** Calls and method references that fetch what a URL names. */
    private static DescribedPredicate<JavaAccess<?>> opensAnAddress() {
        return DescribedPredicate.describe("opens what a URL names", access -> {
            AccessTarget target = access.getTarget();
            return target.getOwner().isEquivalentTo(URL.class)
                    && Set.of("openStream", "openConnection", "getContent").contains(target.getName())
                    || target.getOwner().isEquivalentTo(ImageIO.class) && target.getName().equals("read")
                    && target.getFullName().endsWith("(java.net.URL)");
        });
    }
}
