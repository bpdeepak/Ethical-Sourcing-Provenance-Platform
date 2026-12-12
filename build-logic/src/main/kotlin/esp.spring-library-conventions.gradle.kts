plugins {
    id("esp.java-conventions")
    `java-library`
}

val libs = the<VersionCatalogsExtension>().named("libs")

dependencies {
    // Boot's BOM without applying the Boot plugin: libraries must not build a bootJar
    api(platform(libs.findLibrary("spring-boot-bom").get()))
    annotationProcessor(platform(libs.findLibrary("spring-boot-bom").get()))
    testImplementation(libs.findLibrary("spring-boot-starter-test").get())
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
