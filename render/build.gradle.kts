dependencies {
    api(project(":core"))
}

tasks.named<Test>("test") {
    val images = layout.projectDirectory.dir("src/test/golden")
    val update = providers.gradleProperty("updateGoldenImages").map { it != "false" }.getOrElse(false)
    inputs.files(images).withPropertyName("goldenImages").withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("golden.images", images.asFile.path)
    systemProperty("golden.update", update)
    // Beside the test report, so that CI uploads the pictures of a failed test too.
    systemProperty("golden.failures", layout.buildDirectory.dir("reports/tests/golden").get().asFile.path)
    outputs.upToDateWhen { !update }
}
