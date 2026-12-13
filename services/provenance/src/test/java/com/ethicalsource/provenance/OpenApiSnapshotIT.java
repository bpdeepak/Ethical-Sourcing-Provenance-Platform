package com.ethicalsource.provenance;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.platform.test.OpenApiSnapshot;
import org.junit.jupiter.api.Test;

class OpenApiSnapshotIT extends ProvenanceIT {

    @Test
    void openApiSnapshotIsCurrent() throws Exception {
        var docs = mvc.perform(get("/api/provenance/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        OpenApiSnapshot.verify("provenance", docs);
    }
}
