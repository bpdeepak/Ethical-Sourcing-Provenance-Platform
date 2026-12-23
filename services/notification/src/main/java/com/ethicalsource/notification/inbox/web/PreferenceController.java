package com.ethicalsource.notification.inbox.web;

import com.ethicalsource.notification.inbox.Preference;
import com.ethicalsource.notification.inbox.PreferenceService;
import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/notifications/preferences")
class PreferenceController {

    private final PreferenceService service;

    PreferenceController(PreferenceService service) {
        this.service = service;
    }

    @GetMapping
    PreferenceBody get(CurrentUser user) {
        InboxController.requireReader(user);
        return body(user, service.forUser(user.userId()));
    }

    @PutMapping
    PreferenceBody put(CurrentUser user, @Valid @RequestBody PreferenceBody request) {
        InboxController.requireReader(user);
        if (request.minSeverity() != null && !user.has(Role.OFFICER)) {
            throw new InvalidPreferenceException("Only officers set a minimum severity");
        }
        // the whole preference is replaced, so no severity means the default
        var severity = request.minSeverity() == null ? Preference.DEFAULT.minSeverity() : request.minSeverity();
        var saved = new Preference(request.emailEnabled(), severity);
        service.save(user.userId(), saved);
        return body(user, saved);
    }

    private static PreferenceBody body(CurrentUser user, Preference preference) {
        return new PreferenceBody(preference.emailEnabled(),
                user.has(Role.OFFICER) ? preference.minSeverity() : null);
    }
}
