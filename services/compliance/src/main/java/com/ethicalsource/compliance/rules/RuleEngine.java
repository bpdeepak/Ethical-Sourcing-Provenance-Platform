package com.ethicalsource.compliance.rules;

import com.ethicalsource.compliance.rules.RuleService.ActiveRule;
import com.ethicalsource.compliance.rules.events.RuleViolated;
import com.ethicalsource.compliance.views.SupplierView;
import com.ethicalsource.compliance.views.ViewQueries;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/** Runs every enabled rule for a context and records what fires. */
@Service
public class RuleEngine {

    private final RuleService rules;
    private final ViolationRepository violations;
    private final ViewQueries views;
    private final ApplicationEventPublisher publisher;
    private final ObjectMapper json;
    private final Clock clock;

    RuleEngine(RuleService rules, ViolationRepository violations, ViewQueries views,
            ApplicationEventPublisher publisher, ObjectMapper json, Clock clock) {
        this.rules = rules;
        this.violations = violations;
        this.views = views;
        this.publisher = publisher;
        this.json = json;
        this.clock = clock;
    }

    /** Joins the caller's transaction so a failure here rolls back the inbox mark and the retry reprocesses. */
    @Transactional
    public List<Violation> evaluate(RuleContext ctx, @Nullable UUID sourceEventId) {
        var now = clock.instant();
        var found = new ArrayList<Violation>();
        for (ActiveRule active : rules.enabledFor(ctx.getClass())) {
            hit(active, ctx).filter(hit -> isNew(active, hit, sourceEventId)).ifPresent(hit -> {
                var name = views.supplier(hit.supplierId()).map(SupplierView::name).orElse(null);
                var title = RuleTitles.of(active.rule().type(), hit, name == null ? hit.supplierId() : name);
                found.add(Violation.record(active.rule(), active.type().affectsTrust(), hit, title,
                        evidenceJson(hit.evidence()), sourceEventId, now));
            });
        }
        keepMostSevereTrustEffect(found);
        var saved = violations.saveAll(found);
        for (Violation v : saved) {
            publisher.publishEvent(new RuleViolated(UUID.randomUUID(), now, v.id(), v.ruleId(), v.ruleType().name(),
                    v.supplierId(), v.severity().name(), v.affectsTrust(), v.sourceEventId(), evidenceMap(v)));
            publisher.publishEvent(new ViolationRecorded(v));
        }
        return saved;
    }

    // A scan has no source event to dedupe on, so the same fact would be recorded again on every run
    private boolean isNew(ActiveRule active, RuleHit hit, @Nullable UUID sourceEventId) {
        return sourceEventId != null || !violations.existsByRuleIdAndDedupeKey(active.rule().id(), hit.dedupeKey());
    }

    @SuppressWarnings("unchecked")
    private static java.util.Optional<RuleHit> hit(ActiveRule active, RuleContext ctx) {
        return ((RuleType<Record>) active.type()).evaluate(active.params(), ctx);
    }

    // One bad event costs trust once however many rule instances fire; ties go to the lowest rule id
    private static void keepMostSevereTrustEffect(List<Violation> found) {
        var winner = found.stream().filter(Violation::affectsTrust)
                .max(Comparator.comparing(Violation::severity).thenComparing(Violation::ruleId,
                        Comparator.<UUID>naturalOrder().reversed()))
                .orElse(null);
        found.stream().filter(v -> v != winner && v.affectsTrust()).forEach(Violation::withoutTrustEffect);
    }

    private ParamsJson evidenceJson(Map<String, Object> evidence) {
        try {
            return new ParamsJson(json.writeValueAsString(evidence));
        } catch (JacksonException e) {
            throw new IllegalStateException("Evidence is not serialisable", e);
        }
    }

    private Map<String, Object> evidenceMap(Violation v) {
        try {
            return json.readValue(v.evidence().json(), new tools.jackson.core.type.TypeReference<>() {});
        } catch (JacksonException e) {
            throw new IllegalStateException("Evidence of violation " + v.id() + " is not valid JSON", e);
        }
    }
}
