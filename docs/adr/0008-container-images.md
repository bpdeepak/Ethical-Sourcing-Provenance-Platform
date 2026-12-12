# 0008. Container images: multi-stage Dockerfile with layered jars

Date: 2026-12-12
Status: accepted

## Context

Each Java service needs an image that builds with one command on a machine with no JDK, rebuilds
quickly after code changes, and runs as a non-root user (required later by Kubernetes
`runAsNonRoot`).

## Decision

One shared `deploy/docker/java-service.Dockerfile`, parameterised by `ARG SERVICE`.

- Build stage (`eclipse-temurin:25-jdk`) runs `./gradlew :services:$SERVICE:bootJar -x test` with a
  BuildKit cache mount on `/root/.gradle`, so dependency downloads survive between builds. The
  mount uses `sharing=locked` because Gradle's user home cannot be shared by concurrent builds
  (compose builds both services in parallel).
- `java -Djarmode=tools -jar app.jar extract --layers --launcher` splits the jar into
  dependencies / loader / snapshot / application layers. Dependencies (about 39 MB) rarely change,
  so a code change only rebuilds the ~120 kB application layer.
- Runtime stage (`eclipse-temurin:25-jre`) runs as fixed uid/gid `10001`, listens on 8080 and sets
  `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=75` so the heap follows the container memory limit.
- Compose gives each service `mem_limit: 512m`; images are tagged `esp/<service>:latest` so kind can
  load the same tags.
- Health checks use `bash` `/dev/tcp` because the JRE image has no curl. They must be exec-form
  (`CMD bash -c`): `CMD-SHELL` runs dash, which lacks `/dev/tcp`.

Measured: `esp/supplier` 551 MB, `esp/gateway` 579 MB (uncompressed, including the JRE base).

## Alternatives

- Jib: no Dockerfile and good layering, but needs a Gradle plugin per service and a registry or
  Docker daemon access from Gradle; the Dockerfile keeps the build tool-agnostic and visible.
- Buildpacks (`bootBuildImage`): zero config, but large builder images, slower builds and less
  control over the user and base image.
- Build the jar on the host and `COPY` it: faster, but requires a host JDK, which this setup avoids.

## Consequences

- First build downloads Gradle and all dependencies (several minutes); later builds reuse the cache.
- The build context copies all of `services/` and `libs/`, so a change to any service invalidates
  the build layer of every service; the cache mount keeps that cheap.
