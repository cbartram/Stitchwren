plugins {
    application
}

dependencies {
    implementation(project(":core"))
    implementation(project(":engine"))
    implementation(project(":files"))
    implementation(project(":formats"))
    implementation(project(":render"))
    implementation(libs.picocli)
}

application {
    mainClass = "io.github.cbartram.stitchwren.cli.StitchwrenCli"
    applicationName = "stitchwren"
}

tasks.named<JavaExec>("run") {
    workingDir = rootDir
}
