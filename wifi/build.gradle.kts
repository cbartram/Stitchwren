plugins {
    `java-test-fixtures`
}

dependencies {
    api(project(":engine"))
    api(project(":files"))
    implementation(libs.jackson.databind)

    testImplementation(libs.jqwik)
}
