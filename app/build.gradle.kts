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
    implementation(project(":wifi"))
    implementation(libs.atlantafx) {
        because("the theme must not decide which JavaFX version the app uses")
        exclude(group = "org.openjfx")
    }

    // ModuleRulesTest looks at these too.
    testImplementation(project(":cli"))
    testImplementation(testFixtures(project(":wifi")))
    testImplementation(libs.archunit)
    testImplementation(libs.jqwik)
}

tasks.processResources {
    val projectVersion = version.toString()
    inputs.property("version", projectVersion)
    filesMatching("**/version.properties") {
        expand("version" to projectVersion)
    }
}

val mac = System.getProperty("os.name").startsWith("Mac")
val macIcon = file("src/mac/Stitchwren.icns").absolutePath

tasks.named<JavaExec>("run") {
    notCompatibleWithConfigurationCache("the JavaFX plugin 0.1.0 changes this task while it runs")
    jvmArgs("--enable-native-access=javafx.graphics")
    if (mac) {
        jvmArgs("-Xdock:name=Stitchwren", "-Xdock:icon=$macIcon")
    }
    // For example -PfxArgs="-Dprism.verbose=true -Djavafx.animation.fullspeed=true"
    providers.gradleProperty("fxArgs").orNull?.let { jvmArgs(it.split(" ")) }
}

// A Mac refuses app versions that start with 0, so the app gets the project version with 1 added to the first number:
// 0.2.0 is 1.2.0 and 1.0.0 is 2.0.0. A higher project version is always a higher app version.
val projectVersion = version.toString()
require(Regex("""\d+\.\d+\.\d+""").matches(projectVersion)) {
    "The version in gradle.properties must be three numbers such as 0.2.0, not $projectVersion"
}
val packageVersion = projectVersion.split(".").let { (major, minor, patch) -> "${major.toInt() + 1}.$minor.$patch" }

runtime {
    options = listOf("--strip-debug", "--no-header-files", "--no-man-pages")
    modules = listOf("java.desktop", "java.logging", "java.net.http", "java.xml", "jdk.unsupported")
    jpackage {
        imageName = "Stitchwren"
        installerName = "Stitchwren"
        appVersion = packageVersion
        jvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
        installerType = "dmg"
        if (mac) {
            // The folder has our own Info.plist, which adds why the app looks for devices in the local network.
            imageOptions = listOf("--mac-package-identifier", "io.github.cbartram.stitchwren",
                    "--resource-dir", file("src/mac/resources").absolutePath, "--icon", macIcon)
            // For the disk image itself.
            installerOptions = listOf("--icon", macIcon)
        }
    }
}

tasks.register<Sync>("packageApp") {
    group = "distribution"
    description = "Packages the app with its own Java: a .dmg on a Mac, and a folder with an .exe on Windows."
    dependsOn(if (mac) "jpackage" else "jpackageImage")
    val dmgName = "Stitchwren-$projectVersion.dmg"
    from(layout.buildDirectory.dir("jpackage")) {
        // Copying the .app itself could break its signature.
        if (mac) {
            include("*.dmg")
            // jpackage puts the app version into the name, and the file is named after the project version.
            rename { dmgName }
        }
    }
    into(layout.buildDirectory.dir("package"))
}

if (mac) {
    // The plugin only sees the path of the icon, not that its content changed.
    tasks.matching { it.name in setOf("jpackageImage", "jpackage") }.configureEach { inputs.file(macIcon) }
}

tasks.matching { it.name in setOf("jre", "jpackageImage", "jpackage") }.configureEach {
    notCompatibleWithConfigurationCache("the Beryx runtime plugin 2.0.1 reads the project while it runs")
}
