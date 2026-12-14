package com.ethicalsource.compliance.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ethicalsource.compliance.rules.RuleContext.LedgerTransform;
import com.ethicalsource.compliance.rules.RuleService.ActiveRule;
import com.ethicalsource.compliance.rules.events.RuleViolated;
import com.ethicalsource.compliance.rules.types.YieldExceeded;
import com.ethicalsource.compliance.rules.types.YieldExceeded.YieldParams;
import com.ethicalsource.compliance.views.SupplierView;
import com.ethicalsource.compliance.views.ViewQueries;
import com.ethicalsource.platform.events.IncomingEvent;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.json.JsonMapper;

class RuleEngineTest {

    private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");
    private static final UUID EVENT_ID = UUID.fromString("5d1a7c3e-8b2f-4e90-a6d4-3f5b7c9e1a22");

    private final JsonMapper json = JsonMapper.builder().build();
    private final RuleService ruleService = mock(RuleService.class);
    private final ViolationRepository violations = mock(ViolationRepository.class);
    private final ViewQueries views = mock(ViewQueries.class);
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private RuleEngine engine;
    private YieldExceeded yield;

    @BeforeEach
    void setUp() {
        var refs = YieldReferences.of(List.of(
                new YieldReference("COTTON", "YARN", "kg", "kg", new BigDecimal("0.85"), new BigDecimal("0.95"))));
        yield = new YieldExceeded(() -> refs);
        when(violations.saveAll(any())).thenAnswer(inv -> new ArrayList<Violation>(inv.getArgument(0)));
        when(views.supplier("SUP-001")).thenReturn(
                Optional.of(new SupplierView("SUP-001", "Acme Textiles", "APPROVED", 70, NOW)));
        engine = new RuleEngine(ruleService, violations, views, publisher, json, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private ActiveRule active(String id, Severity severity) {
        var rule = Rule.create(UUID.fromString(id), RuleTypeCode.YIELD_EXCEEDED, "yield " + severity, severity,
                new ParamsJson("{\"tolerancePercent\":5}"), NOW);
        return new ActiveRule(rule, yield, new YieldParams(new BigDecimal("5")));
    }

    private LedgerTransform transform(String in, String out) {
        var payload = json.readTree("""
                {"ledgerType":"TRANSFORM","actorSupplierId":"SUP-001","assets":[
                 {"role":"INPUT","material":"COTTON","quantity":"%s","unit":"kg"},
                 {"role":"OUTPUT","material":"YARN","quantity":"%s","unit":"kg"}]}""".formatted(in, out));
        return new LedgerTransform(new IncomingEvent(EVENT_ID, "provenance.LedgerEventRecorded", 1, NOW, "SUP-001",
                payload));
    }

    @Test
    void onlyTheMostSevereTrustAffectingViolationKeepsItsEffect() {
        when(ruleService.enabledFor(LedgerTransform.class)).thenReturn(List.of(
                active("a0000000-0000-4000-8000-000000000002", Severity.LOW),
                active("a0000000-0000-4000-8000-000000000001", Severity.HIGH)));

        var result = engine.evaluate(transform("100", "120"), EVENT_ID);

        assertThat(result).hasSize(2);
        assertThat(result).filteredOn(Violation::affectsTrust).singleElement()
                .satisfies(v -> assertThat(v.severity()).isEqualTo(Severity.HIGH));
        var published = ArgumentCaptor.forClass(Object.class);
        verify(publisher, org.mockito.Mockito.times(4)).publishEvent(published.capture());
        assertThat(published.getAllValues()).filteredOn(RuleViolated.class::isInstance)
                .map(RuleViolated.class::cast)
                .extracting(RuleViolated::severity, RuleViolated::affectsTrust)
                .containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple("LOW", false),
                        org.assertj.core.groups.Tuple.tuple("HIGH", true));
    }

    @Test
    void equalSeveritiesGoToTheLowestRuleId() {
        when(ruleService.enabledFor(LedgerTransform.class)).thenReturn(List.of(
                active("a0000000-0000-4000-8000-000000000002", Severity.MEDIUM),
                active("a0000000-0000-4000-8000-000000000001", Severity.MEDIUM)));

        var result = engine.evaluate(transform("100", "120"), EVENT_ID);

        assertThat(result).filteredOn(Violation::affectsTrust).singleElement()
                .satisfies(v -> assertThat(v.ruleId()).isEqualTo(UUID.fromString("a0000000-0000-4000-8000-000000000001")));
    }

    @Test
    void recordsRuleVersionParamsSnapshotAndTitleWithTheSupplierName() {
        when(ruleService.enabledFor(LedgerTransform.class)).thenReturn(List.of(
                active("a0000000-0000-4000-8000-000000000001", Severity.HIGH)));

        var v = engine.evaluate(transform("100", "120"), EVENT_ID).getFirst();

        assertThat(v.paramsSnapshot().json()).contains("tolerancePercent");
        assertThat(v.sourceEventId()).isEqualTo(EVENT_ID);
        assertThat(v.supplierId()).isEqualTo("SUP-001");
        assertThat(v.title()).isEqualTo("Output exceeds expected yield on YARN transform");
    }

    @Test
    void nothingFiresNothingIsRecorded() {
        when(ruleService.enabledFor(LedgerTransform.class)).thenReturn(List.of(
                active("a0000000-0000-4000-8000-000000000001", Severity.HIGH)));

        assertThat(engine.evaluate(transform("100", "90"), EVENT_ID)).isEmpty();
    }
}
