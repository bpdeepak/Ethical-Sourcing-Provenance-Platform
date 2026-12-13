package com.ethicalsource.provenance.ethics;

import static com.ethicalsource.provenance.asset.AssetFlows.body;
import static com.ethicalsource.provenance.asset.AssetFlows.createBody;
import static com.ethicalsource.provenance.asset.AssetFlows.post;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.provenance.ProvenanceIT;
import com.zaxxer.hikari.HikariDataSource;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;

class EthicalCheckIT extends ProvenanceIT {

    private static final String ANY_ELIGIBILITY = "/api/suppliers/.*/eligibility";

    @Autowired JdbcClient jdbc;
    @Autowired CircuitBreakerRegistry breakers;
    @Autowired HikariDataSource dataSource;
    @Autowired OAuth2AuthorizedClientService authorizedClients;

    @BeforeEach
    @AfterEach
    void resetBreaker() {
        breakers.circuitBreaker("supplier").reset();
    }

    private MvcResult create(String sup, Map<String, ?> b) throws Exception {
        return post(mvc, json, supplier(sup), "/api/provenance/assets", b);
    }

    private long events(String actor) {
        return jdbc.sql("SELECT count(*) FROM ledger_event WHERE actor_supplier_id = :a").param("a", actor)
                .query(Long.class).single();
    }

    private static long supplierCalls() {
        return WIREMOCK.countRequestsMatching(getRequestedFor(urlPathMatching(ANY_ELIGIBILITY)).build()).getCount();
    }

    private static void stubStatus(int status) {
        WIREMOCK.stubFor(get(urlPathMatching(ANY_ELIGIBILITY)).atPriority(1).willReturn(aResponse().withStatus(status)));
    }

    private static void stubDelay(int millis) {
        WIREMOCK.stubFor(get(urlPathMatching(ANY_ELIGIBILITY)).atPriority(1)
                .willReturn(aResponse().withFixedDelay(millis).withStatus(200)));
    }

    private String assetOf(String sup) throws Exception {
        MvcResult r = create(sup, createBody(UUID.randomUUID(), 5));
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        return body(json, r).get("assets").get(0).get("id").asString();
    }

    private MvcResult ship(String sup, String assetId, String to) throws Exception {
        return post(mvc, json, supplier(sup), "/api/provenance/assets/" + assetId + "/shipments",
                Map.of("requestId", UUID.randomUUID().toString(), "to", to, "siteId", UUID.randomUUID().toString()));
    }

    @Test
    void eligibleCreateCallsSupplierWithServiceTokenAndSite() throws Exception {
        stubEligible("SUP-E1");
        var b = createBody(UUID.randomUUID(), 5);

        assertThat(create("SUP-E1", b).getResponse().getStatus()).isEqualTo(201);

        WIREMOCK.verify(getRequestedFor(urlPathEqualTo("/api/suppliers/SUP-E1/eligibility"))
                .withHeader("Authorization", equalTo("Bearer stub-token"))
                .withQueryParam("material", equalTo("COTTON"))
                .withQueryParam("site", equalTo(b.get("siteId").toString())));
    }

    @Test
    void ineligibleIs422WithReasonsAndNothingIsWritten() throws Exception {
        stubEligibility("SUP-E2", "COTTON", false, "SUPPLIER_BANNED", "SITE_NOT_OWNED");

        MvcResult r = create("SUP-E2", createBody(UUID.randomUUID(), 5));

        assertThat(r.getResponse().getStatus()).isEqualTo(422);
        JsonNode problem = body(json, r);
        assertThat(problem.get("type").asString()).endsWith("/compliance-violation");
        assertThat(problem.get("reasons").valueStream().map(JsonNode::asString).toList())
                .containsExactly("SITE_NOT_OWNED", "SUPPLIER_BANNED");
        assertThat(events("SUP-E2")).isZero();
    }

    @Test
    void unknownSupplierIs422() throws Exception {
        stubStatus(404);

        MvcResult r = create("SUP-E3", createBody(UUID.randomUUID(), 5));

        assertThat(r.getResponse().getStatus()).isEqualTo(422);
        assertThat(r.getResponse().getContentAsString()).contains("UNKNOWN_SUPPLIER");
    }

    @Test
    void slowSupplierFailsClosedWithin3SecondsAndRetryAfter() throws Exception {
        stubDelay(3000);
        long start = System.nanoTime();

        MvcResult r = create("SUP-E4", createBody(UUID.randomUUID(), 5));

        assertThat(r.getResponse().getStatus()).isEqualTo(503);
        assertThat(r.getResponse().getHeader("Retry-After")).isEqualTo("5");
        assertThat(body(json, r).get("type").asString()).endsWith("/supplier-unavailable");
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(3000);
        assertThat(events("SUP-E4")).isZero();
    }

    @Test
    void serverErrorIs503() throws Exception {
        stubStatus(500);

        assertThat(create("SUP-E5", createBody(UUID.randomUUID(), 5)).getResponse().getStatus()).isEqualTo(503);
        assertThat(events("SUP-E5")).isZero();
    }

    @Test
    void forbiddenFromSupplierIsAnOutageNotATrippedBreaker() throws Exception {
        stubStatus(403);

        for (int i = 0; i < 7; i++) {
            assertThat(create("SUP-E6", createBody(UUID.randomUUID(), 5)).getResponse().getStatus()).isEqualTo(503);
        }

        assertThat(supplierCalls()).isEqualTo(7);
    }

    @Test
    void circuitOpensAfterFiveFailuresAndStopsCallingSupplier() throws Exception {
        stubStatus(500);
        for (int i = 0; i < 5; i++) {
            assertThat(create("SUP-E7", createBody(UUID.randomUUID(), 5)).getResponse().getStatus()).isEqualTo(503);
        }
        long before = supplierCalls();

        MvcResult sixth = create("SUP-E7", createBody(UUID.randomUUID(), 5));

        assertThat(sixth.getResponse().getStatus()).isEqualTo(503);
        assertThat(supplierCalls()).isEqualTo(before);
    }

    @Test
    void cancelNeedsNoSupplier() throws Exception {
        stubEligible("SUP-E8");
        stubEligible("SUP-E9");
        String id = assetOf("SUP-E8");
        assertThat(ship("SUP-E8", id, "SUP-E9").getResponse().getStatus()).isEqualTo(200);
        stubStatus(500);

        MvcResult r = post(mvc, json, supplier("SUP-E8"), "/api/provenance/assets/" + id + "/shipments/cancel",
                Map.of("requestId", UUID.randomUUID().toString(), "reason", "changed plan"));

        assertThat(r.getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void replayNeedsNoSupplier() throws Exception {
        stubEligible("SUP-E10");
        var b = createBody(UUID.randomUUID(), 5);
        assertThat(create("SUP-E10", b).getResponse().getStatus()).isEqualTo(201);
        stubStatus(500);

        MvcResult again = create("SUP-E10", b);

        assertThat(again.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(json, again).get("replayed").asBoolean()).isTrue();
    }

    @Test
    void shipToUnknownRecipientIs422() throws Exception {
        stubEligible("SUP-E11");
        String id = assetOf("SUP-E11");
        WIREMOCK.stubFor(get(urlPathEqualTo("/api/suppliers/SUP-GHOST/eligibility"))
                .willReturn(aResponse().withStatus(404)));

        MvcResult r = ship("SUP-E11", id, "SUP-GHOST");

        assertThat(r.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(json, r).get("reasons").valueStream().map(JsonNode::asString).toList())
                .containsExactly("UNKNOWN_RECIPIENT");
    }

    @Test
    void shipToBannedRecipientIsAllowedItFailsAtReceive() throws Exception {
        stubEligible("SUP-E12");
        String id = assetOf("SUP-E12");
        stubEligibility("SUP-BANNED", "COTTON", false, "SUPPLIER_BANNED");

        assertThat(ship("SUP-E12", id, "SUP-BANNED").getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void noConnectionHeldDuringCall() throws Exception {
        stubDelay(3000);
        int callers = dataSource.getMaximumPoolSize() + 2;
        try (var pool = Executors.newFixedThreadPool(callers)) {
            List<Callable<MvcResult>> calls = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                calls.add(() -> create("SUP-E13", createBody(UUID.randomUUID(), 5)));
            }
            for (Future<MvcResult> f : pool.invokeAll(calls)) {
                assertThat(f.get().getResponse().getStatus()).isEqualTo(503);
            }
        }
    }

    @Test
    void hungTokenEndpointFailsClosedQuickly() throws Exception {
        stubEligible("SUP-E14");
        // The service token is cached across tests, so force a fresh fetch.
        authorizedClients.removeAuthorizedClient("esp-provenance", "esp-provenance");
        WIREMOCK.stubFor(post(urlPathEqualTo("/realms/esp/protocol/openid-connect/token")).atPriority(1)
                .willReturn(aResponse().withFixedDelay(5000).withStatus(200)));
        long start = System.nanoTime();

        MvcResult r = create("SUP-E14", createBody(UUID.randomUUID(), 5));

        assertThat(r.getResponse().getStatus()).isEqualTo(503);
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(4000);
        assertThat(events("SUP-E14")).isZero();
        authorizedClients.removeAuthorizedClient("esp-provenance", "esp-provenance");
    }
}
