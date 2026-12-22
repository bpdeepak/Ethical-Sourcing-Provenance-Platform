plugins {
    id("esp.spring-library-conventions")
    `java-test-fixtures`
}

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
    annotationProcessor("org.springframework.boot:spring-boot-configuration-processor")

    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation(libs.spring.security.test)
    testImplementation(libs.wiremock)
    testImplementation("org.springframework.kafka:spring-kafka")
    testImplementation("org.springframework.boot:spring-boot-kafka")
    testImplementation(project(":libs:contracts"))
    testImplementation(libs.testcontainers.kafka)
    testImplementation("org.awaitility:awaitility")
}
