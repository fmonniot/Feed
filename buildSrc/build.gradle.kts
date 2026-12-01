// Build logic shared by the module build scripts. Kept deliberately tiny: only
// pure functions that need unit tests live here (run them with
// `./gradlew -p buildSrc test`).
plugins {
    `kotlin-dsl`
}

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}
