dependencies {
    api(project(":core"))
    api(project(":engine"))
    api(project(":formats"))

    testImplementation(libs.jqwik)
}
