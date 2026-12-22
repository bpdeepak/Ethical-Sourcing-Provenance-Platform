package com.ethicalsource.notification.inbox.web;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;

record ReadAllRequest(@NotNull Instant before) {}
