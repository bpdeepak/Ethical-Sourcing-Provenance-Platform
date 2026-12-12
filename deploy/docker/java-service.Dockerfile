# syntax=docker/dockerfile:1
# Build any Java service: docker build -f deploy/docker/java-service.Dockerfile --build-arg SERVICE=supplier .
FROM eclipse-temurin:25-jdk AS build
ARG SERVICE
WORKDIR /src
COPY gradlew settings.gradle.kts ./
COPY gradle gradle
COPY build-logic build-logic
COPY libs libs
COPY services services
# Locked sharing serializes parallel service builds: Gradle's home cannot be shared by concurrent processes.
RUN --mount=type=cache,target=/root/.gradle,sharing=locked \
    ./gradlew --no-daemon :services:${SERVICE}:bootJar -x test \
    && jar="$(ls services/${SERVICE}/build/libs/*.jar | grep -v -- '-plain' | head -n1)" \
    && java -Djarmode=tools -jar "$jar" extract --layers --launcher --destination /extract

FROM eclipse-temurin:25-jre
# Fixed uid so Kubernetes can enforce runAsNonRoot with a numeric user.
RUN groupadd --gid 10001 app && useradd --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin app
WORKDIR /app
# Least-changing layers first so code changes only rebuild the last one.
COPY --from=build /extract/dependencies/ ./
COPY --from=build /extract/spring-boot-loader/ ./
COPY --from=build /extract/snapshot-dependencies/ ./
COPY --from=build /extract/application/ ./
USER 10001:10001
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
EXPOSE 8080
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
