plugins {
    java
    jacoco
}

group = "com.ethicalsource"

java {
    toolchain { languageVersion = JavaLanguageVersion.of(25) }
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-parameters")
    options.encoding = "UTF-8"
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // Gradle does not forward -D to test workers; the OpenAPI snapshot tests read this flag.
    val updateSnapshots = providers.systemProperty("esp.openapi.update").orElse("false")
    inputs.property("esp.openapi.update", updateSnapshots)
    inputs.files(fileTree(rootProject.layout.projectDirectory.dir("frontend/openapi")))
        .withPropertyName("openApiSnapshots")
    systemProperty("esp.openapi.update", updateSnapshots.get())
}

tasks.jacocoTestReport {
    dependsOn(tasks.test)
}

tasks.check {
    dependsOn(tasks.jacocoTestReport)
}
