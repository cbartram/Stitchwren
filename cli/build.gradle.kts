plugins {
    application
}

dependencies {
    implementation(project(":core"))
    implementation(project(":engine"))
    implementation(project(":files"))
    implementation(project(":formats"))
    implementation(project(":render"))
    implementation(project(":wifi"))
    implementation(libs.picocli)

    testImplementation(testFixtures(project(":wifi")))
}

application {
    mainClass = "io.github.cbartram.stitchwren.cli.StitchwrenCli"
    applicationName = "stitchwren"
}

tasks.processResources {
    val projectVersion = version.toString()
    inputs.property("version", projectVersion)
    filesMatching("**/version.properties") {
        expand("version" to projectVersion)
    }
}

tasks.test {
    systemProperty("stitchwren.version", version)
}

tasks.named<JavaExec>("run") {
    workingDir = rootDir
}
