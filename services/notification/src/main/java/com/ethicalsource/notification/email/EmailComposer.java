package com.ethicalsource.notification.email;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.stereotype.Component;

/** One plain-text message to one address. */
@Component
class EmailComposer {

    private final String from;

    EmailComposer(@Value("${esp.email.from}") String from) {
        this.from = from;
    }

    SimpleMailMessage compose(String title, String body, String to) {
        var mail = new SimpleMailMessage();
        mail.setFrom(from);
        mail.setTo(to);
        // Titles carry other parties' text, so nothing in them may start a new header
        mail.setSubject(title.replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}]+", " ").strip());
        mail.setText(body);
        return mail;
    }
}
