package com.ethicalsource.notification;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.javamail.JavaMailSenderImpl;

class HealthIT extends NotificationIT {

    @Autowired private JavaMailSenderImpl mail;

    @Test
    void healthIsUpWhileMailpitIsUnreachable() throws Exception {
        int port = mail.getPort();
        mail.setPort(1); // nothing listens there; repointing the sender spares a second context
        try {
            assertThatThrownBy(mail::testConnection).hasMessageContaining("connect");
            mvc.perform(get("/actuator/health"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UP"));
        } finally {
            mail.setPort(port);
        }
    }
}
