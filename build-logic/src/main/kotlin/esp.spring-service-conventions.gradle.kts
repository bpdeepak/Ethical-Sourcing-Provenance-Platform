plugins {
    id("esp.java-conventions")
    id("org.springframework.boot")
}

val libs = the<VersionCatalogsExtension>().named("libs")

dependencies {
    implementation(platform(libs.findLibrary("spring-boot-bom").get()))
    implementation(platform(libs.findLibrary("spring-cloud-bom").get()))
    testImplementation(platform(libs.findLibrary("testcontainers-bom").get()))

    annotationProcessor(platform(libs.findLibrary("spring-boot-bom").get()))
    implementation(project(":libs:platform-starter"))

    testImplementation(libs.findLibrary("spring-boot-starter-test").get())
    testImplementation(libs.findLibrary("spring-security-test").get())
    testImplementation(libs.findLibrary("testcontainers-junit").get())
    testImplementation(libs.findLibrary("testcontainers-postgresql").get())
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
