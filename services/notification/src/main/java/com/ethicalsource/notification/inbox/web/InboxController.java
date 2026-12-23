package com.ethicalsource.notification.inbox.web;

import com.ethicalsource.notification.inbox.InboxQueries;
import com.ethicalsource.notification.inbox.InboxService;
import com.ethicalsource.notification.inbox.NotificationResponse;
import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/notifications")
class InboxController {

    private final InboxQueries queries;
    private final InboxService service;

    InboxController(InboxQueries queries, InboxService service) {
        this.queries = queries;
        this.service = service;
    }

    @GetMapping
    PagedModel<NotificationResponse> list(CurrentUser user,
            @RequestParam(defaultValue = "false") boolean unread,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        requireReader(user);
        return new PagedModel<>(queries.list(user, unread, page, size));
    }

    @GetMapping("/unread-count")
    UnreadCountResponse unreadCount(CurrentUser user) {
        requireReader(user);
        return new UnreadCountResponse(queries.unreadCount(user));
    }

    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void read(CurrentUser user, @PathVariable UUID id) {
        requireReader(user);
        service.markRead(user, id);
    }

    @PostMapping("/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void readAll(CurrentUser user, @Valid @RequestBody ReadAllRequest body) {
        requireReader(user);
        service.markAllRead(user, body.before());
    }

    static void requireReader(CurrentUser user) {
        user.requireAny(Role.OFFICER, Role.SUPPLIER, Role.AUDITOR);
    }
}
