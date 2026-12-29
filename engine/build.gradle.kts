dependencies {
    api(project(":core"))
    implementation(libs.jackson.databind)

    // The pictures of a plan before and after another order of sewing are compared.
    testImplementation(project(":render"))
    testImplementation(libs.jqwik)
}
