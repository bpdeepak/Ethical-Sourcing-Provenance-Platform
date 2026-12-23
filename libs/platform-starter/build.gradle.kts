plugins {
    id("esp.spring-library-conventions")
    `java-test-fixtures`
}

// Separate because the other tests need a classpath without JDBC, like gateway's
val auditingTest = sourceSets.create("auditingTest") {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
configurations["auditingTestImplementation"].extendsFrom(configurations.testImplementation.get())
configurations["auditingTestRuntimeOnly"].extendsFrom(configurations.testRuntimeOnly.get())

dependencies {
    api("org.springframework.boot:spring-boot-starter-webmvc")
    api("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    api("org.springframework.boot:spring-boot-starter-opentelemetry")
    api("org.springframework.boot:spring-boot-starter-actuator")
    api("org.springframework.boot:spring-boot-starter-validation")
    compileOnly("org.jspecify:jspecify")
    compileOnly("org.springframework.kafka:spring-kafka")
    compileOnly(project(":libs:contracts"))
    compileOnly(libs.springdoc.webmvc.api)
    compileOnly(platform(libs.spring.modulith.bom))
    compileOnly("org.springframework.modulith:spring-modulith-events-api")
    compileOnly("org.springframework:spring-tx")
    compileOnly("org.aspectj:aspectjweaver")
    annotationProcessor("org.springframework.boot:spring-boot-configuration-processor")

    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation(libs.spring.security.test)
    testImplementation(libs.wiremock)
    testImplementation("org.springframework.kafka:spring-kafka")
    testImplementation("org.springframework.boot:spring-boot-kafka")
    testImplementation(project(":libs:contracts"))
    testImplementation(libs.testcontainers.kafka)
    testImplementation("org.awaitility:awaitility")

    "auditingTestImplementation"(platform(libs.spring.modulith.bom))
    "auditingTestImplementation"("org.springframework.modulith:spring-modulith-events-api")
    "auditingTestImplementation"("org.springframework.boot:spring-boot-starter-aspectj")
    "auditingTestImplementation"("org.springframework.boot:spring-boot-starter-jdbc")
    "auditingTestImplementation"(libs.testcontainers.postgresql)
    "auditingTestRuntimeOnly"("org.postgresql:postgresql")
}

val auditingTestTask = tasks.register<Test>("auditingTest") {
    description = "Runs the @Audited tests against a real database."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    testClassesDirs = auditingTest.output.classesDirs
    classpath = auditingTest.runtimeClasspath
}

tasks.test {
    finalizedBy(auditingTestTask)
}

tasks.check {
    dependsOn(auditingTestTask)
}
