dependencies {
    api(project(":core"))
    implementation(libs.jackson.databind)

    // The pictures of a plan before and after another order of sewing are compared.
    testImplementation(project(":render"))
    // What is written has to be where the outline of a design says it is.
    testImplementation(project(":formats"))
    testImplementation(libs.jqwik)
}
