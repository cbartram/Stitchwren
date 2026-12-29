plugins {
    alias(libs.plugins.javafx) apply false
    alias(libs.plugins.runtime) apply false
}

val catalog = libs

subprojects {
    apply(plugin = "java-library")

    group = "io.github.cbartram.stitchwren"

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion = JavaLanguageVersion.of(catalog.versions.java.get())
            vendor = JvmVendorSpec.ADOPTIUM
        }
    }

    dependencies {
        "compileOnly"(catalog.lombok)
        "annotationProcessor"(catalog.lombok)
        "testCompileOnly"(catalog.lombok)
        "testAnnotationProcessor"(catalog.lombok)

        "testImplementation"(platform(catalog.junit.bom))
        "testImplementation"(catalog.junit.jupiter)
        "testImplementation"(catalog.assertj)
        "testRuntimeOnly"(catalog.junit.platform.launcher)
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-serial", "-Werror"))
    }

    tasks.withType<AbstractArchiveTask>().configureEach {
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }

    tasks.named<Jar>("jar") {
        from(rootProject.files("LICENSE", "NOTICE.md")) {
            into("META-INF")
        }
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        maxHeapSize = "1g"
        systemProperty("java.awt.headless", "true")
        // The app refuses every dialog of the system, every printer and quitting, so that no test reaches the screen.
        systemProperty("stitchwren.noSystemDialogs", "true")
        systemProperty("junit.jupiter.execution.parallel.enabled", "true")
        systemProperty("junit.jupiter.execution.parallel.mode.default", "concurrent")
    }
}
