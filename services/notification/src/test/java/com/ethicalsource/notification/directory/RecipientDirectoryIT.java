package com.ethicalsource.notification.directory;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.notification.NotificationIT;
import com.ethicalsource.notification.inbox.Audience;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;

class RecipientDirectoryIT extends NotificationIT {

    private static final String AUDITOR_ID = "a2000000-0000-4000-8000-000000000001";

    private final List<String> created = new ArrayList<>();

    // Other ITs expect the imported users only
    @AfterEach
    void removeCreatedUsers() {
        var admin = admin();
        created.forEach(id -> admin.delete().uri("/users/{id}", id).retrieve().toBodilessEntity());
    }

    @Test
    void officersAreFoundByRealmRole() {
        assertThat(recipients.find(Audience.officers())).extracting(Recipient::email)
                .containsExactly("officer@demo.esp");
    }

    @Test
    void aSupplierIdMatchesExactlyAndOnlyEnabledVerifiedUsersCount() {
        createSupplier("near@demo.esp", "SUP-0010", true, true);
        createSupplier("disabled@demo.esp", "SUP-001", false, true);
        createSupplier("unverified@demo.esp", "SUP-001", true, false);

        assertThat(recipients.find(Audience.supplier("SUP-001"))).extracting(Recipient::email)
                .containsExactly("supplier.cotton@demo.esp");
        assertThat(recipients.find(Audience.supplier("SUP-0010"))).extracting(Recipient::email)
                .containsExactly("near@demo.esp");
    }

    @Test
    void aMatchingSupplierIdWithoutTheSupplierRoleIsNotMailed() {
        createUser("no-role@demo.esp", "SUP-001", true, true);

        assertThat(recipients.find(Audience.supplier("SUP-001"))).extracting(Recipient::email)
                .containsExactly("supplier.cotton@demo.esp");
    }

    @Test
    void aSupplierWithMoreUsersThanOnePageIsReadInFull() {
        for (int i = 0; i < 101; i++) {
            createSupplier("page" + i + "@demo.esp", "SUP-777", true, true);
        }

        assertThat(recipients.find(Audience.supplier("SUP-777"))).hasSize(101);
    }

    @Test
    void aUserIsFoundByIdAndAnUnknownIdIsNobody() {
        assertThat(recipients.find(Audience.user(AUDITOR_ID)))
                .containsExactly(new Recipient(AUDITOR_ID, "auditor@demo.esp"));
        assertThat(recipients.find(Audience.user(UUID.randomUUID().toString()))).isEmpty();
    }

    @Test
    void demoUsersHaveFixedIds() {
        assertThat(recipients.find(Audience.officers()))
                .containsExactly(new Recipient("a2000000-0000-4000-8000-000000000002", "officer@demo.esp"));
        assertThat(recipients.find(Audience.supplier("SUP-001")))
                .containsExactly(new Recipient("a2000000-0000-4000-8000-000000000003", "supplier.cotton@demo.esp"));
        assertThat(recipients.find(Audience.supplier("SUP-002")))
                .containsExactly(new Recipient("a2000000-0000-4000-8000-000000000004", "supplier.spinning@demo.esp"));
        assertThat(recipients.find(Audience.supplier("SUP-003")))
                .containsExactly(new Recipient("a2000000-0000-4000-8000-000000000005", "supplier.weaving@demo.esp"));
        assertThat(recipients.find(Audience.supplier("SUP-004")))
                .containsExactly(new Recipient("a2000000-0000-4000-8000-000000000006", "supplier.garment@demo.esp"));
    }

    private void createSupplier(String email, String supplierId, boolean enabled, boolean verified) {
        var id = createUser(email, supplierId, enabled, verified);
        var role = admin().get().uri("/roles/supplier").retrieve().body(Map.class);
        admin().post().uri("/users/{id}/role-mappings/realm", id).contentType(MediaType.APPLICATION_JSON)
                .body(List.of(role)).retrieve().toBodilessEntity();
    }

    private String createUser(String email, String supplierId, boolean enabled, boolean verified) {
        var location = admin().post().uri("/users").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("username", email, "email", email, "enabled", enabled, "emailVerified", verified,
                        "attributes", Map.of("supplier_id", List.of(supplierId))))
                .retrieve().toBodilessEntity().getHeaders().getLocation();
        var id = location.getPath().substring(location.getPath().lastIndexOf('/') + 1);
        created.add(id);
        return id;
    }

    private static RestClient admin() {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("grant_type", "password");
        form.add("client_id", "admin-cli");
        form.add("username", "admin");
        form.add("password", "admin");
        var token = RestClient.create(keycloakUrl()).post().uri("/realms/master/protocol/openid-connect/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(Map.class);
        return RestClient.builder().baseUrl(keycloakUrl() + "/admin/realms/esp")
                .defaultHeader("Authorization", "Bearer " + token.get("access_token")).build();
    }
}
