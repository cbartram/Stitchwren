dependencies {
    api(project(":core"))
    api(project(":engine"))
    api(project(":formats"))

    implementation(libs.jackson.databind)

    testImplementation(libs.jqwik)
}
