rootProject.name = "ethical-sourcing-provenance-platform"

pluginManagement {
    includeBuild("build-logic")
}

dependencyResolutionManagement {
    repositories { mavenCentral() }
}

// Include only modules that exist yet, so each later task just adds its directory.
listOf("libs:platform-starter", "libs:contracts", "services:supplier", "services:provenance", "services:compliance", "services:notification", "services:gateway")
    .filter { file(it.replace(':', '/')).isDirectory }
    .forEach { include(it) }
