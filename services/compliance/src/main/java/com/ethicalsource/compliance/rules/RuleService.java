package com.ethicalsource.compliance.rules;

import com.ethicalsource.platform.auditing.Audited;
import com.ethicalsource.platform.web.NotFoundException;
import jakarta.validation.Validator;
import java.time.Clock;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
public class RuleService {

    /** A rule paired with its type and parsed parameters, ready to evaluate. */
    public record ActiveRule(Rule rule, RuleType<?> type, Record params) {}

    private final RuleRepository rules;
    private final Map<RuleTypeCode, RuleType<?>> types;
    private final ObjectMapper json;
    private final Validator validator;
    private final Clock clock;

    RuleService(RuleRepository rules, List<RuleType<?>> types, ObjectMapper json, Validator validator, Clock clock) {
        this.rules = rules;
        this.types = new EnumMap<>(RuleTypeCode.class);
        types.forEach(t -> this.types.put(t.code(), t));
        this.json = json;
        this.validator = validator;
        this.clock = clock;
    }

    public List<RuleType<?>> types() {
        return types.values().stream().toList();
    }

    public List<Rule> list() {
        return rules.findAllByOrderByCreatedAtAscIdAsc();
    }

    public Rule get(UUID id) {
        return rules.findById(id).orElseThrow(() -> new NotFoundException("Rule " + id + " not found"));
    }

    @Transactional
    @Audited(action = "rule.create", subjectType = "RULE", subjectId = "#result.id")
    public Rule create(RuleTypeCode type, String name, Severity severity, Map<String, Object> params) {
        var stored = validated(type, params);
        return rules.save(Rule.create(UUID.randomUUID(), type, name, severity, stored, clock.instant()));
    }

    @Transactional
    @Audited(action = "rule.update", subjectType = "RULE", subjectId = "#id")
    public Rule update(UUID id, String name, Severity severity, Map<String, Object> params, boolean enabled,
            long version) {
        var rule = get(id);
        rule.update(name, severity, validated(rule.type(), params), enabled, version, clock.instant());
        return rules.save(rule);
    }

    /** Enabled rules whose type is triggered by the given context variant, oldest first. */
    public List<ActiveRule> enabledFor(Class<? extends RuleContext> context) {
        return rules.findByEnabledTrueOrderByCreatedAtAscIdAsc().stream()
                .filter(r -> types.get(r.type()).trigger().equals(context))
                .map(r -> new ActiveRule(r, types.get(r.type()), parse(r)))
                .toList();
    }

    public Map<String, Object> paramsOf(Rule rule) {
        try {
            return json.readValue(rule.params().json(), new tools.jackson.core.type.TypeReference<>() {});
        } catch (JacksonException e) {
            throw new IllegalStateException("Stored params of rule " + rule.id() + " are not valid JSON", e);
        }
    }

    private Record parse(Rule rule) {
        try {
            return json.readValue(rule.params().json(), types.get(rule.type()).paramsType());
        } catch (JacksonException e) {
            throw new IllegalStateException("Stored params of rule " + rule.id() + " do not fit its type", e);
        }
    }

    private ParamsJson validated(RuleTypeCode type, Map<String, Object> params) {
        var paramsType = types.get(type).paramsType();
        Record parsed;
        try {
            parsed = json.convertValue(params == null ? Map.of() : params, paramsType);
        } catch (IllegalArgumentException | JacksonException e) {
            throw new InvalidRuleException("Parameters do not fit rule type " + type);
        }
        var violations = validator.validate(parsed);
        if (!violations.isEmpty()) {
            var detail = violations.stream().map(v -> v.getPropertyPath() + " " + v.getMessage()).sorted()
                    .collect(Collectors.joining("; "));
            throw new InvalidRuleException("Invalid parameters: " + detail);
        }
        try {
            return new ParamsJson(json.writeValueAsString(parsed));
        } catch (JacksonException e) {
            throw new IllegalStateException("Could not serialise parameters of rule type " + type, e);
        }
    }
}
