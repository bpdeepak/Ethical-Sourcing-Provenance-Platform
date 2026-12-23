package com.ethicalsource.notification.actions.web;

import com.ethicalsource.notification.actions.ActionLog;
import com.ethicalsource.notification.directory.UserNames;
import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.jspecify.annotations.Nullable;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/actions")
class ActionController {

    private final ActionLog log;

    private final UserNames names;

    ActionController(ActionLog log, UserNames names) {
        this.log = log;
        this.names = names;
    }

    @GetMapping
    PagedModel<ActionResponse> listActions(CurrentUser user,
            @RequestParam(required = false) @Nullable String actorId,
            @RequestParam(required = false) @Nullable String action,
            @RequestParam(required = false) @Nullable String subjectType,
            @RequestParam(required = false) @Nullable String subjectId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        user.requireAny(Role.OFFICER);
        var entries = log.list(actorId, action, subjectType, subjectId, page, size);
        var actorNames = names.of(entries.map(ActionResponse::actorId).getContent());
        return new PagedModel<>(entries.map(e -> e.withActorName(actorNames.get(e.actorId()))));
    }
}
