package com.ethicalsource.compliance.rules;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.compliance.rules.RuleContext.Banned;
import com.ethicalsource.compliance.rules.RuleContext.CertificateScan;
import com.ethicalsource.compliance.rules.RuleContext.LedgerTransform;
import com.ethicalsource.compliance.rules.RuleContext.TrustChanged;
import com.ethicalsource.compliance.rules.types.CertificateExpiring;
import com.ethicalsource.compliance.rules.types.CertificateExpiring.WindowParams;
import com.ethicalsource.compliance.rules.types.SupplierBanned;
import com.ethicalsource.compliance.rules.types.SupplierBanned.NoParams;
import com.ethicalsource.compliance.rules.types.TrustScoreBelow;
import com.ethicalsource.compliance.rules.types.TrustScoreBelow.ThresholdParams;
import com.ethicalsource.compliance.rules.types.YieldExceeded;
import com.ethicalsource.compliance.rules.types.YieldExceeded.YieldParams;
import com.ethicalsource.compliance.views.CertificateView;
import com.ethicalsource.platform.events.IncomingEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class RuleTypesTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);

    @Test
    void trustScoreBelowFiresOnTheDownwardCrossingOnly() {
        var rule = new TrustScoreBelow();
        var params = new ThresholdParams(50);

        assertThat(rule.evaluate(params, new TrustChanged("SUP-001", 55, 45))).hasValueSatisfying(hit -> {
            assertThat(hit.supplierId()).isEqualTo("SUP-001");
            assertThat(hit.dedupeKey()).isEqualTo("SUP-001");
        });
        assertThat(rule.evaluate(params, new TrustChanged("SUP-001", 45, 40))).isEmpty();
        assertThat(rule.evaluate(params, new TrustChanged("SUP-001", 60, 55))).isEmpty();
        assertThat(rule.evaluate(params, new TrustChanged("SUP-001", 50, 49))).isPresent();
    }

    @Test
    void supplierBannedAlwaysFires() {
        var hit = new SupplierBanned().evaluate(new NoParams(), new Banned("SUP-002", "failed audit"));

        assertThat(hit).hasValueSatisfying(h -> {
            assertThat(h.supplierId()).isEqualTo("SUP-002");
            assertThat(h.dedupeKey()).isEqualTo("SUP-002");
        });
    }

    @Test
    void certificateExpiringFiresOnDayThirtyNotThirtyOne() {
        var rule = new CertificateExpiring();
        var params = new WindowParams(30);

        assertThat(rule.evaluate(params, new CertificateScan(cert(TODAY.plusDays(30), "VALID"), TODAY))).hasValueSatisfying(
                h -> assertThat(h.dedupeKey()).isEqualTo("11111111-1111-4111-8111-111111111111"));
        assertThat(rule.evaluate(params, new CertificateScan(cert(TODAY.plusDays(31), "VALID"), TODAY))).isEmpty();
        assertThat(rule.evaluate(params, new CertificateScan(cert(TODAY.plusDays(5), "EXPIRED"), TODAY))).isEmpty();
    }

    @Test
    void onlyYieldExceededAffectsTrust() {
        var types = Stream.<RuleType<?>>of(new YieldExceeded(() -> YieldReferences.of(List.of())),
                new TrustScoreBelow(), new SupplierBanned(), new CertificateExpiring());

        assertThat(types.filter(RuleType::affectsTrust).map(RuleType::code)).containsExactly(RuleTypeCode.YIELD_EXCEEDED);
    }

    @Test
    void yieldExceededEvaluatesATransformEvent() {
        var refs = YieldReferences.of(List.of(
                new YieldReference("COTTON", "YARN", "kg", "kg", new BigDecimal("0.85"), new BigDecimal("0.95"))));
        var rule = new YieldExceeded(() -> refs);
        var params = new YieldParams(new BigDecimal("5"));

        assertThat(rule.evaluate(params, transform("100", "99"))).isEmpty();
        assertThat(rule.evaluate(params, transform("100", "100"))).hasValueSatisfying(hit -> {
            assertThat(hit.supplierId()).isEqualTo("SUP-001");
            assertThat(hit.dedupeKey()).isEqualTo(EVENT_ID.toString());
            assertThat(hit.evidence()).containsEntry("inputTotal", "100").containsEntry("maxYield", "0.95");
            assertThat(hit.evidence().get("outputAssetIds"))
                    .isEqualTo(List.of("33333333-3333-4333-8333-333333333333"));
        });
    }

    @Test
    void yieldEvidenceRecordsHowMuchOfTheOffendingMaterialCameOut() {
        var refs = YieldReferences.of(List.of(
                new YieldReference("COTTON", "YARN", "kg", "kg", new BigDecimal("0.85"), new BigDecimal("0.95")),
                new YieldReference("COTTON", "COTTON", "kg", "kg", new BigDecimal("0.95"), new BigDecimal("1.0"))));
        var assets = """
                [{"id":"11111111-1111-4111-8111-111111111111","role":"INPUT","material":"COTTON","quantity":"1000","unit":"kg"},
                 {"id":"33333333-3333-4333-8333-333333333333","role":"OUTPUT","material":"YARN","quantity":"1020","unit":"kg"},
                 {"id":"44444444-4444-4444-8444-444444444444","role":"OUTPUT","material":"COTTON","quantity":"50","unit":"kg"}]""";

        var hit = new YieldExceeded(() -> refs).evaluate(new YieldParams(new BigDecimal("5")),
                new LedgerTransform(event("TRANSFORM", assets)));

        assertThat(hit).hasValueSatisfying(h -> assertThat(h.evidence()).containsEntry("material", "YARN")
                .containsEntry("materialTotal", "1020").containsEntry("outputTotal", "1070"));
    }

    @Test
    void yieldExceededIgnoresOtherLedgerTypes() {
        var rule = new YieldExceeded(() -> YieldReferences.of(List.of()));
        var shipped = new LedgerTransform(event("SHIP", "[]"));

        assertThat(rule.evaluate(new YieldParams(new BigDecimal("5")), shipped)).isEmpty();
    }

    private static final UUID EVENT_ID = UUID.fromString("5d1a7c3e-8b2f-4e90-a6d4-3f5b7c9e1a22");

    private static LedgerTransform transform(String in, String out) {
        var assets = """
                [{"id":"11111111-1111-4111-8111-111111111111","role":"INPUT","material":"COTTON","quantity":"%s","unit":"kg"},
                 {"id":"33333333-3333-4333-8333-333333333333","role":"OUTPUT","material":"YARN","quantity":"%s","unit":"kg"}]"""
                .formatted(in, out);
        return new LedgerTransform(event("TRANSFORM", assets));
    }

    private static IncomingEvent event(String ledgerType, String assets) {
        var payload = JsonMapper.builder().build().readTree(
                "{\"ledgerType\":\"%s\",\"actorSupplierId\":\"SUP-001\",\"assets\":%s}".formatted(ledgerType, assets));
        return new IncomingEvent(EVENT_ID, "provenance.LedgerEventRecorded", 1, Instant.parse("2026-12-14T10:00:00Z"),
                "SUP-001", payload);
    }

    private static CertificateView cert(LocalDate validTo, String status) {
        return new CertificateView(UUID.fromString("11111111-1111-4111-8111-111111111111"), "SUP-001", "GOTS",
                List.of("COTTON"), validTo, status);
    }
}
