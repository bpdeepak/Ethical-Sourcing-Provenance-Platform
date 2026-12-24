# syntax=docker/dockerfile:1
# Build any Java service: docker build -f deploy/docker/java-service.Dockerfile --build-arg SERVICE=supplier .
# One stage builds every service, so the five images share a single Gradle run.
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle.kts gradle.properties ./
COPY gradle gradle
COPY build-logic build-logic
COPY libs libs
COPY services services
# Locked because Gradle's home cannot be shared by concurrent builds.
RUN --mount=type=cache,target=/root/.gradle,sharing=locked \
    set -e; \
    ./gradlew --no-daemon bootJar; \
    for dir in services/*/; do \
      jar="$(ls "$dir"build/libs/*.jar | grep -v -- '-plain' | head -n1)"; \
      java -Djarmode=tools -jar "$jar" extract --layers --launcher --destination "/extract/$(basename "$dir")"; \
    done

FROM eclipse-temurin:25-jre
ARG SERVICE
# Fixed uid so Kubernetes can enforce runAsNonRoot with a numeric user.
RUN groupadd --gid 10001 app && useradd --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin app
WORKDIR /app
# Least-changing layers first so code changes only rebuild the last one.
COPY --from=build /extract/${SERVICE}/dependencies/ ./
COPY --from=build /extract/${SERVICE}/spring-boot-loader/ ./
COPY --from=build /extract/${SERVICE}/snapshot-dependencies/ ./
COPY --from=build /extract/${SERVICE}/application/ ./
USER 10001:10001
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50 -XX:+UseCompactObjectHeaders"
EXPOSE 8080
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
