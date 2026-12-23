package com.ethicalsource.notification.inbox.web;

import com.ethicalsource.notification.inbox.Severity;
import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.Nullable;

record PreferenceBody(@NotNull Boolean emailEnabled, @Nullable Severity minSeverity) {}
