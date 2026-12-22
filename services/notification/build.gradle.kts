plugins {
    id("esp.spring-service-conventions")
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-aspectj")
    implementation("org.springframework.boot:spring-boot-starter-data-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation(platform(libs.spring.modulith.bom))
    implementation(project(":libs:contracts"))
    implementation("org.springframework.modulith:spring-modulith-starter-core")
    // Also the producer that dead-lettering needs
    implementation("org.springframework.boot:spring-boot-starter-kafka")
    implementation("org.springframework.boot:spring-boot-starter-mail")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-client")
    implementation(libs.springdoc.webmvc.api)
    runtimeOnly("org.postgresql:postgresql")
    compileOnly("org.jspecify:jspecify")

    testImplementation(testFixtures(project(":libs:platform-starter")))
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.springframework.boot:spring-boot-starter-data-jdbc-test")
    testImplementation("org.springframework.modulith:spring-modulith-starter-test")
    testImplementation(libs.testcontainers.kafka)
    testImplementation("org.awaitility:awaitility")
}

tasks.test {
    // Deleting a snapshot must rerun the test that recreates or checks it
    inputs.files(fileTree(rootProject.layout.projectDirectory.dir("frontend/openapi")))
        .withPropertyName("openApiSnapshots")
}
