plugins {
    id("esp.spring-service-conventions")
}

dependencies {
    implementation("org.springframework.cloud:spring-cloud-starter-gateway-server-webmvc")
    // Apache client speaks plain HTTP/1.1 with pooling; the JDK client attempts an h2c upgrade some upstreams drop
    implementation("org.apache.httpcomponents.client5:httpclient5")
    implementation("io.lettuce:lettuce-core")
    implementation(libs.bucket4j.lettuce)
    compileOnly("org.jspecify:jspecify")

    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation(libs.wiremock)
}
