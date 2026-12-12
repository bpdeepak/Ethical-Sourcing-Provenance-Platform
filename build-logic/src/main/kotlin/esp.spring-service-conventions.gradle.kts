plugins {
    id("esp.java-conventions")
    id("org.springframework.boot")
}

val libs = the<VersionCatalogsExtension>().named("libs")

dependencies {
    implementation(platform(libs.findLibrary("spring-boot-bom").get()))
    implementation(platform(libs.findLibrary("spring-cloud-bom").get()))
    testImplementation(platform(libs.findLibrary("testcontainers-bom").get()))

    // Optional until the starter module exists (added by a later task)
    findProject(":libs:platform-starter")?.let { implementation(it) }

    testImplementation(libs.findLibrary("spring-boot-starter-test").get())
    testImplementation(libs.findLibrary("spring-security-test").get())
    testImplementation(libs.findLibrary("testcontainers-junit").get())
    testImplementation(libs.findLibrary("testcontainers-postgresql").get())
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
