package com.ethicalsource.compliance.rules.web;

import com.ethicalsource.compliance.rules.Rule;
import com.ethicalsource.compliance.rules.RuleTypeCode;
import com.ethicalsource.compliance.rules.Severity;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record RuleResponse(UUID id, RuleTypeCode type, String name, Severity severity, Map<String, Object> params,
        boolean enabled, Instant createdAt, Instant updatedAt, long version) {

    static RuleResponse of(Rule rule, Map<String, Object> params) {
        return new RuleResponse(rule.id(), rule.type(), rule.name(), rule.severity(), params, rule.enabled(),
                rule.createdAt(), rule.updatedAt(), rule.version());
    }
}
