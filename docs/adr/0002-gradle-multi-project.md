# 0002. Gradle multi-project build with convention plugins

Date: 2026-12-12
Status: accepted

## Context

The platform is several Spring Boot services plus a shared starter library, all at the repo root.
They need identical Java settings, test setup and dependency versions, and one command that builds
and tests everything.

## Decision

Use a single Gradle multi-project build (Gradle 9.9, Kotlin DSL) with:

- a version catalog (`gradle/libs.versions.toml`) as the only place versions are pinned;
- convention plugins in an included build (`build-logic`): `esp.java-conventions`,
  `esp.spring-library-conventions`, `esp.spring-service-conventions`;
- the Gradle wrapper, so no global Gradle install is needed;
- `settings.gradle.kts` includes a module only when its directory exists.

Spring Boot is 4.2 on Java 25. The newest minors were pinned as released; if one breaks the
build we drop to the previous minor and record it here.

## Alternatives

- Maven multi-module with a parent POM: works, but sharing logic means inheritance or plugins
  configured per module, and there is no build cache of comparable quality.
- Separate repository per service: heavy for a solo project and makes cross-cutting changes
  (shared starter, API changes) a multi-repo dance.
- Gradle with `allprojects {}` / `subprojects {}` blocks: shared config, but implicit and hard to
  test; convention plugins make each module opt in explicitly.

## Consequences

- Shared conventions live in one place; a service build file is a few lines.
- The build cache and parallel execution cover the whole repo; `./gradlew check` runs everything.
- Contributors need to learn convention plugins, and Kotlin DSL gives slower first-time
  configuration than Groovy.
