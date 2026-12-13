package com.ethicalsource.platform.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Compares a service's OpenAPI document with the committed snapshot the SPA client is generated from. */
public final class OpenApiSnapshot {

    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .build();

    private OpenApiSnapshot() {}

    public static void verify(String service, String apiDocs) throws IOException {
        var actual = normalise(apiDocs);
        var file = repoRoot().resolve("frontend/openapi/" + service + ".json");
        if (Boolean.getBoolean("esp.openapi.update")) {
            Files.createDirectories(file.getParent());
            Files.writeString(file, actual);
            return;
        }
        if (!Files.exists(file) || !Files.readString(file).equals(actual)) {
            throw new AssertionError("OpenAPI snapshot out of date: rerun with -Desp.openapi.update=true ("
                    + file + ")");
        }
    }

    // Sorted keys (maps, not trees, so ordering is applied recursively) and no servers: the URL varies per run.
    private static String normalise(String apiDocs) {
        JsonNode tree = MAPPER.readTree(apiDocs);
        var map = MAPPER.convertValue(tree, java.util.Map.class);
        map.remove("servers");
        return MAPPER.writeValueAsString(map) + "\n";
    }

    // Test workers start in the module directory, so walk up to the repo root.
    private static Path repoRoot() {
        var dir = Path.of("").toAbsolutePath();
        while (dir != null && !Files.exists(dir.resolve("settings.gradle.kts"))) {
            dir = dir.getParent();
        }
        if (dir == null) {
            throw new IllegalStateException("settings.gradle.kts not found above " + Path.of("").toAbsolutePath());
        }
        return dir;
    }
}
