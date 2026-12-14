package com.ethicalsource.compliance;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.platform.test.OpenApiSnapshot;
import org.junit.jupiter.api.Test;

class OpenApiSnapshotIT extends ComplianceIT {

    @Test
    void openApiSnapshotIsCurrent() throws Exception {
        var docs = mvc.perform(get("/api/compliance/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        OpenApiSnapshot.verify("compliance", docs);
    }
}
