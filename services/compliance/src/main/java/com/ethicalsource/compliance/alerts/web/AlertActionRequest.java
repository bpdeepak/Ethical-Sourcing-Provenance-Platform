package com.ethicalsource.compliance.alerts.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Acknowledge carries only the version the client saw. */
public record AlertActionRequest(@NotNull Long version) {

    /** Resolve and dismiss also need a note. */
    public record Noted(@NotNull Long version, @NotBlank @Size(max = 2000) String note) {}
}
