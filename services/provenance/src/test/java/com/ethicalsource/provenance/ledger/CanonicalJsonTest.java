package com.ethicalsource.provenance.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CanonicalJsonTest {

    @Test
    void sortsKeysAndEscapesStrings() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("b", "1");
        m.put("a", Arrays.asList(true, null, "é\n"));

        assertThat(CanonicalJson.bytes(m))
                .isEqualTo("{\"a\":[true,null,\"é\\n\"],\"b\":\"1\"}".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void ordersKeysByUtf16CodeUnits() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("z", "1");
        m.put("é", "2");

        assertThat(new String(CanonicalJson.bytes(m), StandardCharsets.UTF_8)).isEqualTo("{\"z\":\"1\",\"é\":\"2\"}");
    }

    @Test
    void orderingUsesCodeUnitsNotCodePoints() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("～", "1");
        m.put("😀", "2");

        assertThat(new String(CanonicalJson.bytes(m), StandardCharsets.UTF_8))
                .isEqualTo("{\"😀\":\"2\",\"～\":\"1\"}");
    }

    @Test
    void escapesControlCharactersAndQuotes() {
        assertThat(new String(CanonicalJson.bytes("\b\t\n\f\r\"\\\u0001\u001f/"), StandardCharsets.UTF_8))
                .isEqualTo("\"\\b\\t\\n\\f\\r\\\"\\\\\\u0001\\u001f/\"");
    }

    @Test
    void rejectsNumbers() {
        assertThatThrownBy(() -> CanonicalJson.bytes(1)).isInstanceOf(IllegalArgumentException.class);
    }
}
