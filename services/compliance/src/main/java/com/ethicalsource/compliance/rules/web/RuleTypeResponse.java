package com.ethicalsource.compliance.rules.web;

import com.ethicalsource.compliance.rules.RuleType;
import com.ethicalsource.compliance.rules.RuleTypeCode;
import java.util.Map;

public record RuleTypeResponse(RuleTypeCode code, String description, String trigger, boolean affectsTrust,
        Map<String, Object> paramsSchema) {

    static RuleTypeResponse of(RuleType<?> type) {
        return new RuleTypeResponse(type.code(), type.description(), type.trigger().getSimpleName(),
                type.affectsTrust(), type.paramsSchema());
    }
}
