package com.ethicalsource.supplier.supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ethicalsource.platform.test.OpenApiSnapshot;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
        "esp.security.issuer=http://localhost:8180/realms/esp",
        "esp.security.jwk-set-uri=http://localhost:1/certs",
        "ESP_OTEL_ENABLED=false"})
@AutoConfigureMockMvc
@Testcontainers
class SupplierApiIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;

    private static RequestPostProcessor token(String role, String supplierId) {
        return jwt().jwt(j -> {
            j.subject("user-1").claim("realm_access", Map.of("roles", List.of(role)));
            if (supplierId != null) {
                j.claim("supplier_id", supplierId);
            }
        });
    }

    private static final RequestPostProcessor OFFICER = token("officer", null);

    private String create(String name) throws Exception {
        var body = mvc.perform(post("/api/suppliers").with(OFFICER).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","country":"IN","contactEmail":"a@acme.example"}""".formatted(name)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asString();
    }

    @Test
    void officerCreatesThenApprovesAndSecondApproveConflicts() throws Exception {
        var id = create("Approve Me");

        mvc.perform(post("/api/suppliers/{id}/approve", id).with(OFFICER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
        mvc.perform(post("/api/suppliers/{id}/approve", id).with(OFFICER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(endsWith("illegal-state-transition")));
    }

    @ParameterizedTest
    @CsvSource({
            "true,  reject,    APPROVED",
            "false, ban,       PENDING",
            "true,  reinstate, APPROVED"})
    void outOfOrderLifecycleCommandIs409AndChangesNothing(boolean approveFirst, String command,
            String expectedStatus) throws Exception {
        var id = create("Order " + command);
        if (approveFirst) {
            mvc.perform(post("/api/suppliers/{id}/approve", id).with(OFFICER)).andExpect(status().isOk());
        }
        var before = json.readTree(mvc.perform(get("/api/suppliers/{id}", id).with(OFFICER))
                .andReturn().getResponse().getContentAsString());

        mvc.perform(post("/api/suppliers/{id}/{command}", id, command).with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"reason":"because"}"""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(endsWith("illegal-state-transition")));

        mvc.perform(get("/api/suppliers/{id}", id).with(OFFICER))
                .andExpect(jsonPath("$.status").value(expectedStatus))
                .andExpect(jsonPath("$.version").value(before.get("version").asLong()));
    }

    @Test
    void banAndReinstateCarryReason() throws Exception {
        var id = create("Ban Me");
        mvc.perform(post("/api/suppliers/{id}/approve", id).with(OFFICER)).andExpect(status().isOk());

        mvc.perform(post("/api/suppliers/{id}/ban", id).with(OFFICER).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"forced labour"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BANNED"))
                .andExpect(jsonPath("$.bannedReason").value("forced labour"));
        mvc.perform(post("/api/suppliers/{id}/reinstate", id).with(OFFICER)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"reason":"resolved"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.bannedReason").doesNotExist());
    }

    @Test
    void supplierReadsOwnRecordButNotAnothers() throws Exception {
        var own = create("Own Ltd");
        var other = create("Other Ltd");
        var owner = token("supplier", own);

        mvc.perform(get("/api/suppliers/{id}", own).with(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(own));
        mvc.perform(get("/api/suppliers/{id}", other).with(owner))
                .andExpect(status().isForbidden());
    }

    @Test
    void supplierCannotAddSiteToAnotherSupplier() throws Exception {
        var own = create("Mine Ltd");
        var other = create("Theirs Ltd");
        int before = jdbc.sql("SELECT count(*) FROM site").query(Integer.class).single();

        mvc.perform(post("/api/suppliers/{id}/sites", other).with(token("supplier", own))
                        .contentType(MediaType.APPLICATION_JSON).content(SITE))
                .andExpect(status().isForbidden());

        assertThat(jdbc.sql("SELECT count(*) FROM site").query(Integer.class).single()).isEqualTo(before);
    }

    private static final String SITE = """
            {"name":"Farm 1","kind":"FARM","latitude":12.97,"longitude":77.59}""";

    @Test
    void ownerManagesSitesAndProfile() throws Exception {
        var id = create("Sites Ltd");
        var owner = token("supplier", id);

        var created = mvc.perform(post("/api/suppliers/{id}/sites", id).with(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(SITE))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("FARM"))
                .andReturn().getResponse().getContentAsString();
        var siteId = json.readTree(created).get("id").asString();

        mvc.perform(put("/api/suppliers/{id}/sites/{s}", id, siteId).with(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Mill 1","kind":"MILL","latitude":1.5,"longitude":2.5}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Mill 1"));
        mvc.perform(put("/api/suppliers/{id}/profile", id).with(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Renamed Ltd","contactEmail":"new@x.example"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed Ltd"))
                .andExpect(jsonPath("$.sites[0].name").value("Mill 1"));
        mvc.perform(delete("/api/suppliers/{id}/sites/{s}", id, siteId).with(owner))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/suppliers/{id}", id).with(owner))
                .andExpect(jsonPath("$.sites").isEmpty());
    }

    @Test
    void outOfRangeLatitudeIs400() throws Exception {
        var id = create("Range Ltd");
        mvc.perform(post("/api/suppliers/{id}/sites", id).with(OFFICER).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"X","kind":"FARM","latitude":91,"longitude":0}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("latitude"));
    }

    @Test
    void unknownSupplierIs404() throws Exception {
        mvc.perform(get("/api/suppliers/SUP-999").with(OFFICER)).andExpect(status().isNotFound());
    }

    @Test
    void listFiltersByNameAndStatus() throws Exception {
        create("Zebra Textiles");
        mvc.perform(get("/api/suppliers").param("q", "zEBRA").param("status", "PENDING").with(token("auditor", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("Zebra Textiles"))
                .andExpect(jsonPath("$.content[0].status").value("PENDING"))
                .andExpect(jsonPath("$.page.totalElements").value(1));
    }

    @Test
    void auditorCanListButNotApprove() throws Exception {
        var id = create("Audit Target");
        var auditor = token("auditor", null);

        mvc.perform(get("/api/suppliers").with(auditor)).andExpect(status().isOk());
        mvc.perform(post("/api/suppliers/{id}/approve", id).with(auditor)).andExpect(status().isForbidden());
    }

    @Test
    void meEndpointStillWorks() throws Exception {
        mvc.perform(get("/api/suppliers/me").with(token("supplier", "SUP-001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.supplierId").value("SUP-001"));
    }

    private String createIn(String name, String command) throws Exception {
        var id = create(name);
        if (command.equals("approve") || command.equals("ban")) {
            mvc.perform(post("/api/suppliers/{id}/approve", id).with(OFFICER)).andExpect(status().isOk());
        }
        if (command.equals("ban")) {
            mvc.perform(post("/api/suppliers/{id}/ban", id).with(OFFICER).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"reason\":\"x\"}")).andExpect(status().isOk());
        }
        if (command.equals("reject")) {
            mvc.perform(post("/api/suppliers/{id}/reject", id).with(OFFICER).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"reason\":\"x\"}")).andExpect(status().isOk());
        }
        return id;
    }

    @Test
    void directoryListsApprovedAndBannedOnly() throws Exception {
        var approved = createIn("Status Approved", "approve");
        var banned = createIn("Status Banned", "ban");
        var pending = createIn("Status Pending", "none");
        var rejected = createIn("Status Rejected", "reject");

        mvc.perform(get("/api/suppliers/directory").param("q", "Status ").with(OFFICER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id").value(containsInAnyOrder(approved, banned)))
                .andExpect(jsonPath("$[*].id").value(not(
                        hasItems(pending, rejected))));
    }

    @Test
    void directoryHidesPrivateFields() throws Exception {
        var id = createIn("Dir Private", "approve");
        mvc.perform(post("/api/suppliers/{id}/sites", id).with(OFFICER)
                .contentType(MediaType.APPLICATION_JSON).content(SITE)).andExpect(status().isCreated());

        var body = mvc.perform(get("/api/suppliers/directory").param("ids", id).with(OFFICER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Dir Private"))
                .andExpect(jsonPath("$[0].country").value("IN"))
                .andExpect(jsonPath("$[0].sites[0].name").value("Farm 1"))
                .andExpect(jsonPath("$[0].sites[0].kind").value("FARM"))
                .andReturn().getResponse().getContentAsString();

        for (var forbidden : List.of("trustScore", "status", "contactEmail", "bannedReason")) {
            assertThat(body).doesNotContain("\"" + forbidden + "\"");
        }
    }

    @Test
    void directoryOpenToEveryRoleButNotAnonymous() throws Exception {
        for (var role : List.of(token("supplier", "SUP-001"), token("auditor", null), OFFICER)) {
            mvc.perform(get("/api/suppliers/directory").with(role)).andExpect(status().isOk());
        }
        mvc.perform(get("/api/suppliers/directory")).andExpect(status().isUnauthorized());
    }

    @Test
    void directoryFiltersByIdsAndName() throws Exception {
        var a = createIn("Filter Alpha", "approve");
        var b = createIn("Filter Beta", "ban");
        createIn("Filter Gamma", "approve");
        createIn("100% Pure Filter", "approve");

        // Results are ordered by name, so Alpha precedes Beta.
        mvc.perform(get("/api/suppliers/directory").param("ids", a + "," + b).with(OFFICER))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(a))
                .andExpect(jsonPath("$[1].id").value(b));
        mvc.perform(get("/api/suppliers/directory").param("ids", a + ", " + b + ",").with(OFFICER))
                .andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/suppliers/directory").param("q", "%").with(OFFICER))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("100% Pure Filter"));
        mvc.perform(get("/api/suppliers/directory").param("q", "fILTER b").with(OFFICER))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(b));
    }

    @Test
    void directoryRejectsMoreThan100Ids() throws Exception {
        var ids = IntStream.rangeClosed(1, 101).mapToObj(i -> "SUP-" + i)
                .collect(Collectors.joining(","));

        mvc.perform(get("/api/suppliers/directory").param("ids", ids).with(OFFICER))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void directoryCapsAt200Entries() throws Exception {
        jdbc.sql("""
                INSERT INTO supplier (id, name, country, contact_email, status, trust_score, created_at,
                                      updated_at, version)
                SELECT 'CAP-' || n, 'Capped ' || lpad(n::text, 3, '0'), 'IN', 'c@x.example', 'APPROVED', 50,
                       now(), now(), 0
                FROM generate_series(1, 205) n""").update();

        mvc.perform(get("/api/suppliers/directory").param("q", "Capped ").with(OFFICER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(200))
                .andExpect(jsonPath("$[0].name").value("Capped 001"))
                .andExpect(jsonPath("$[199].name").value("Capped 200"));
    }

    @Test
    void directoryPathIsNotTreatedAsSupplierId() throws Exception {
        // get(id) would answer 404 for the unknown id "directory"
        mvc.perform(get("/api/suppliers/directory").with(OFFICER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    @Test
    void apiDocsArePublic() throws Exception {
        mvc.perform(get("/api/suppliers/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.openapi").exists());
    }

    @Test
    void openApiSnapshotIsCurrent() throws Exception {
        var docs = mvc.perform(get("/api/suppliers/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        OpenApiSnapshot.verify("supplier", docs);
    }
}
