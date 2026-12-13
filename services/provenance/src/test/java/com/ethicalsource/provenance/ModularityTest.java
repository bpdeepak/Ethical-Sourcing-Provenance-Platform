package com.ethicalsource.provenance;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

class ModularityTest {

    @Test
    void moduleStructureIsValid() {
        ApplicationModules.of(ProvenanceApplication.class).verify();
    }
}
