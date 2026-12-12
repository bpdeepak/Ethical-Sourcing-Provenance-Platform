plugins {
    id("esp.java-conventions")
    `java-library`
}

dependencies {
    // Boot BOM only version-manages Jackson 3; no Spring on this module's classpath
    implementation(platform(libs.spring.boot.bom))
    api("tools.jackson.core:jackson-databind")
    implementation(libs.json.schema.validator)
    compileOnly("org.jspecify:jspecify")

    testImplementation(platform(libs.spring.boot.bom))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.assertj:assertj-core")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
