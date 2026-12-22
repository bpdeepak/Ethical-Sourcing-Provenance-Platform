package com.ethicalsource.notification.email;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class EmailComposerTest {

    private final EmailComposer composer = new EmailComposer("no-reply@demo.esp");

    @Test
    void lineBreaksInATitleCannotAddAHeader() {
        var mail = composer.compose("Alert\r\nBcc: x@evil.test\u0085\u2028end\u0000", "line one\nline two", "a@b.test");

        assertThat(mail.getSubject()).isEqualTo("Alert Bcc: x@evil.test end");
        assertThat(mail.getTo()).containsExactly("a@b.test");
        assertThat(mail.getBcc()).isNull();
        assertThat(mail.getFrom()).isEqualTo("no-reply@demo.esp");
        assertThat(mail.getText()).isEqualTo("line one\nline two");
    }
}
