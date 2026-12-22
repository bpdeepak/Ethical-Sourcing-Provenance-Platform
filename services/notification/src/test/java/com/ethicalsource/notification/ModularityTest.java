package com.ethicalsource.notification;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

class ModularityTest {

    @Test
    void moduleStructureIsValid() {
        ApplicationModules.of(NotificationApplication.class).verify();
    }
}
