dependencies {
    api(project(":core"))

    testImplementation(libs.jqwik)
}

// Compares the codecs with pyembroidery. It needs Python, so the build doesn't depend on it. See tools/oracle.
val oracle: SourceSet = sourceSets.create("oracle") {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
configurations[oracle.implementationConfigurationName].extendsFrom(configurations.implementation.get())
configurations[oracle.compileOnlyConfigurationName].extendsFrom(configurations.compileOnly.get())
configurations[oracle.annotationProcessorConfigurationName].extendsFrom(configurations.annotationProcessor.get())

tasks.register<Exec>("oracle") {
    group = "verification"
    description = "Compares the readers and writers with pyembroidery in both directions."
    val tools = rootProject.layout.projectDirectory.dir("tools/oracle").asFile
    val windows = System.getProperty("os.name").startsWith("Windows")
    val python = tools.resolve(if (windows) ".venv/Scripts/python.exe" else ".venv/bin/python")
    val java = javaToolchains.launcherFor(java.toolchain).map { it.executablePath.asFile.path }
    val classpath: FileCollection = oracle.runtimeClasspath
    val work = layout.buildDirectory.dir("oracle").get().asFile
    inputs.files(classpath)
    doFirst {
        require(python.exists()) { "Set up tools/oracle first, see its README" }
        commandLine(python.path, tools.resolve("oracle.py").path, java.get(), classpath.asPath, work.path)
    }
}
