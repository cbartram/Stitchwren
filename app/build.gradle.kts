plugins {
    application
    alias(libs.plugins.javafx)
    alias(libs.plugins.runtime)
}

application {
    mainClass = "io.github.cbartram.stitchwren.app.Main"
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}

javafx {
    version = libs.versions.javafx.get()
    modules("javafx.controls")
}

dependencies {
    implementation(project(":core"))
    implementation(project(":engine"))
    implementation(project(":files"))
    implementation(project(":formats"))
    implementation(project(":render"))
    implementation(libs.atlantafx) {
        because("the theme must not decide which JavaFX version the app uses")
        exclude(group = "org.openjfx")
    }

    testImplementation(libs.archunit)
}

tasks.named<JavaExec>("run") {
    notCompatibleWithConfigurationCache("the JavaFX plugin 0.1.0 changes this task while it runs")
    jvmArgs("--enable-native-access=javafx.graphics")
    // For example -PfxArgs="-Dprism.verbose=true -Djavafx.animation.fullspeed=true"
    providers.gradleProperty("fxArgs").orNull?.let { jvmArgs(it.split(" ")) }
}

val mac = System.getProperty("os.name").startsWith("Mac")

runtime {
    options = listOf("--strip-debug", "--no-header-files", "--no-man-pages")
    modules = listOf("java.desktop", "java.logging", "java.net.http", "java.xml", "jdk.unsupported")
    jpackage {
        imageName = "Stitchwren"
        // A Mac refuses versions that start with 0.
        appVersion = "1.0.0"
        jvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
        installerType = "dmg"
        if (mac) {
            imageOptions = listOf("--mac-package-identifier", "io.github.cbartram.stitchwren")
        }
    }
}

tasks.register<Sync>("packageApp") {
    group = "distribution"
    description = "Packages the app with its own Java: a .dmg on a Mac, and a folder with an .exe on Windows."
    dependsOn(if (mac) "jpackage" else "jpackageImage")
    from(layout.buildDirectory.dir("jpackage")) {
        // Copying the .app itself could break its signature.
        if (mac) include("*.dmg")
    }
    into(layout.buildDirectory.dir("package"))
}

tasks.matching { it.name in setOf("jre", "jpackageImage", "jpackage") }.configureEach {
    notCompatibleWithConfigurationCache("the Beryx runtime plugin 2.0.1 reads the project while it runs")
}
