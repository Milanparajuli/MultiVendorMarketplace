package com.multivendor.marketplace.vendor;

import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.vendor.client.AuthClient;
import com.multivendor.marketplace.vendor.client.AuthClient.AuthUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The onboarding story of the guide (chapter 3) end to end, plus the security rules around it. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(VendorTestSupport.class)
class VendorFlowIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    com.multivendor.marketplace.shared.test.TestTenant testTenant;
    @Autowired
    com.multivendor.marketplace.shared.persistence.tenant.QuotaCounter quotas;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcClient jdbc;
    @MockitoBean
    AuthClient auth;

    @MockitoBean
    com.multivendor.marketplace.vendor.client.InvitationMailApi mail;

    final UUID moderator = UUID.randomUUID();
    final UUID finance = UUID.randomUUID();
    final UUID admin = UUID.randomUUID();

    @BeforeEach
    void authKnowsEveryone() {
        given(auth.getUser(any())).willAnswer(call -> user(call.getArgument(0), "owner-" + call.getArgument(0) + "@example.com"));
    }

    static ResultMatcher envelope(boolean success, String code) {
        return result -> {
            JsonNode body = new JsonMapper().readTree(result.getResponse().getContentAsString());
            assertThat(body.propertyNames()).containsExactly("status", "code", "message", "data", "errors", "timestamp", "traceId");
            assertThat(body.get("status").asBoolean()).isEqualTo(success);
            assertThat(body.get("code").asString()).isEqualTo(code);
        };
    }

    @Test
    void aNewMarketplaceIsSetUpWhenTenantServiceAnnouncesIt() throws Exception {
        com.multivendor.marketplace.shared.test.TenantProvisioningCheck.newMarketplaceIsSetUp(mvc, jdbc,
                VendorTestSupport.serviceToken("tenant-service", "internal events.deliver"), "vendors");
    }

    @Test
    void himalayanCraftsIsOnboardedFollowingEveryRule() throws Exception {
        UUID gita = UUID.randomUUID();
        String vendorId = apply(gita, "Himalayan Crafts");

        // One open application per owner.
        send(post("/api/v1/vendors"), applyBody("Himalayan Crafts Again", "2026-11"), gita)
                .andExpect(status().isConflict()).andExpect(envelope(false, "APPLICATION_ALREADY_EXISTS"));

        // No approval without a verified payout account.
        send(post("/api/v1/admin/vendors/" + vendorId + "/review"), Map.of("decision", "APPROVE"), moderator, Role.MODERATOR)
                .andExpect(status().isUnprocessableContent()).andExpect(envelope(false, "PAYOUT_ACCOUNT_NOT_VERIFIED"));

        // Gita submits her bank account; responses only ever show the last four digits.
        String accountId = data(send(post("/api/v1/vendors/" + vendorId + "/payout-accounts"), Map.of("method", "BANK_TRANSFER",
                "accountName", "Himalayan Crafts Pvt Ltd", "accountNumber", "0012345678901", "bankName", "Nabil Bank"), gita)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.accountNumber").value("****8901"))
                .andExpect(jsonPath("$.data.status").value("PENDING_VERIFICATION"))).get("id").asString();
        String stored = jdbc.sql("select account_number_encrypted from vendor_payout_accounts where id = ?::uuid")
                .param(accountId).query(String.class).single();
        assertThat(stored).startsWith("v1:").doesNotContain("0012345678901");

        // A moderator cannot verify payouts; finance can, and the reveal is audited.
        send(post("/api/v1/admin/vendors/" + vendorId + "/payout-accounts/" + accountId + "/verify"), null, moderator, Role.MODERATOR)
                .andExpect(status().isForbidden()).andExpect(envelope(false, "FORBIDDEN"));
        send(post("/api/v1/admin/vendors/" + vendorId + "/payout-accounts/" + accountId + "/reveal"), null, finance, Role.FINANCE)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.accountNumber").value("0012345678901"));
        send(post("/api/v1/admin/vendors/" + vendorId + "/payout-accounts/" + accountId + "/verify"), null, finance, Role.FINANCE)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("VERIFIED"));
        assertThat(auditCount(vendorId, "PAYOUT_ACCOUNT_REVEALED")).isEqualTo(1);

        // The applicant can never approve herself, whatever roles she holds.
        send(post("/api/v1/admin/vendors/" + vendorId + "/review"), Map.of("decision", "APPROVE"), gita, Role.MODERATOR)
                .andExpect(status().isForbidden()).andExpect(envelope(false, "SELF_REVIEW_FORBIDDEN"));

        send(post("/api/v1/admin/vendors/" + vendorId + "/review"), Map.of("decision", "APPROVE"), moderator, Role.MODERATOR)
                .andExpect(status().isOk()).andExpect(envelope(true, "SUCCESS"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
        verify(auth).grantRole(gita, Role.VENDOR_OWNER);

        // Now public, without private details.
        String slug = jdbc.sql("select slug from vendors where id = ?::uuid").param(vendorId).query(String.class).single();
        mvc.perform(get("/api/v1/stores/" + slug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("Himalayan Crafts"))
                .andExpect(jsonPath("$.data.registrationNumber").doesNotExist())
                .andExpect(jsonPath("$.data.contactPhone").doesNotExist());

        send(get("/api/v1/admin/vendors/" + vendorId + "/status-history"), null, admin, Role.ADMIN)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[1].toStatus").value("ACTIVE"));
    }

    @Test
    void reviewersCanAskForMoreInformationAndApplicantsResubmit() throws Exception {
        UUID owner = UUID.randomUUID();
        String vendorId = apply(owner, "Quick Deals Co");
        // The application is announced, so the marketplace's reviewers are told (from null: a new application).
        org.assertj.core.api.Assertions.assertThat(statusAnnouncements(vendorId))
                .containsExactly("null>PENDING_REVIEW");

        send(post("/api/v1/admin/vendors/" + vendorId + "/review"), Map.of("decision", "REJECT"), moderator, Role.MODERATOR)
                .andExpect(status().isBadRequest()).andExpect(envelope(false, "VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
        send(post("/api/v1/admin/vendors/" + vendorId + "/review"),
                Map.of("decision", "REQUEST_INFO", "reason", "Registration certificate has expired"), moderator, Role.MODERATOR)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("NEEDS_INFO"))
                .andExpect(jsonPath("$.data.statusReason").value("Registration certificate has expired"));

        send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/vendors/" + vendorId + "/application"),
                applicationBody("Quick Deals Company"), owner)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.businessName").value("Quick Deals Company"));
        send(post("/api/v1/vendors/" + vendorId + "/application/resubmit"), null, owner)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"));
        org.assertj.core.api.Assertions.assertThat(statusAnnouncements(vendorId))
                .containsExactly("null>PENDING_REVIEW", "PENDING_REVIEW>NEEDS_INFO", "NEEDS_INFO>PENDING_REVIEW");
        // Not editable once back in review.
        send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/vendors/" + vendorId + "/application"),
                applicationBody("Sneaky Rename"), owner)
                .andExpect(status().isConflict()).andExpect(envelope(false, "APPLICATION_NOT_EDITABLE"));
        send(post("/api/v1/admin/vendors/" + vendorId + "/review"),
                Map.of("decision", "REJECT", "reason", "Payout account belongs to another person"), moderator, Role.MODERATOR)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("REJECTED"));
        // Rejected is final.
        send(post("/api/v1/admin/vendors/" + vendorId + "/review"), Map.of("decision", "APPROVE"), moderator, Role.MODERATOR)
                .andExpect(status().isConflict()).andExpect(envelope(false, "INVALID_STATUS_TRANSITION"));
    }

    @Test
    void applicationNeedsTheCurrentAgreementAndValidInput() throws Exception {
        UUID owner = UUID.randomUUID();
        send(post("/api/v1/vendors"), applyBody("Old Terms Shop", "2025-01"), owner)
                .andExpect(status().isUnprocessableContent()).andExpect(envelope(false, "AGREEMENT_VERSION_OUTDATED"));
        Map<String, Object> notAccepted = new java.util.HashMap<>(applyBody("Shop", "2026-11"));
        notAccepted.put("acceptAgreement", false);
        send(post("/api/v1/vendors"), notAccepted, owner)
                .andExpect(status().isBadRequest()).andExpect(envelope(false, "VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("acceptAgreement")));
        send(post("/api/v1/vendors"), Map.of("application", Map.of("businessName", "x"), "agreementVersion", "2026-11",
                "acceptAgreement", true), owner)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("application.contactEmail")))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("application.categories")));
    }

    @Test
    void vendorDataIsVisibleToItsMembersOnly() throws Exception {
        UUID owner = UUID.randomUUID();
        String vendorId = apply(owner, "Everest Weaves");
        UUID stranger = UUID.randomUUID();

        send(get("/api/v1/vendors/" + vendorId), null, stranger)
                .andExpect(status().isNotFound()).andExpect(envelope(false, "VENDOR_NOT_FOUND"));
        send(get("/api/v1/vendors/" + vendorId + "/payout-accounts"), null, stranger)
                .andExpect(status().isNotFound());
        send(get("/api/v1/admin/vendors"), null, stranger, Role.CUSTOMER)
                .andExpect(status().isForbidden()).andExpect(envelope(false, "FORBIDDEN"));
        send(get("/api/v1/vendors/mine"), null, owner)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].vendorId").value(vendorId))
                .andExpect(jsonPath("$.data[0].role").value("OWNER"))
                .andExpect(jsonPath("$.data[0].permissions").value(hasItem("MANAGE_PAYOUTS")));
        // Pending vendors are not public.
        mvc.perform(get("/api/v1/stores/everest-weaves")).andExpect(status().isNotFound());
    }

    @Test
    void ownersManageStaffWithLimitedPermissions() throws Exception {
        UUID gita = UUID.randomUUID();
        String vendorId = activeVendor(gita, "Pema Family Crafts");
        UUID pema = UUID.randomUUID();
        given(auth.findByEmail("pema@example.com")).willReturn(Optional.of(user(pema, "pema@example.com")));
        given(auth.findByEmail("ghost@example.com")).willReturn(Optional.empty());

        send(post("/api/v1/vendors/" + vendorId + "/members"), Map.of("email", "pema@example.com", "permissions", List.of("MANAGE_PAYOUTS")), gita)
                .andExpect(status().isUnprocessableContent()).andExpect(envelope(false, "PERMISSION_NOT_ASSIGNABLE"));
        send(post("/api/v1/vendors/" + vendorId + "/members"), Map.of("email", "ghost@example.com", "permissions", List.of("MANAGE_ORDERS")), gita)
                .andExpect(status().isUnprocessableContent()).andExpect(envelope(false, "STAFF_USER_NOT_FOUND"));
        String memberId = data(send(post("/api/v1/vendors/" + vendorId + "/members"),
                Map.of("email", "pema@example.com", "permissions", List.of("MANAGE_ORDERS")), gita)
                .andExpect(status().isCreated())).get("id").asString();
        verify(auth).grantRole(pema, Role.VENDOR_STAFF);

        // Pema can see the vendor but not its bank details or team.
        send(get("/api/v1/vendors/" + vendorId), null, pema).andExpect(status().isOk());
        send(get("/api/v1/vendors/" + vendorId + "/payout-accounts"), null, pema)
                .andExpect(status().isForbidden()).andExpect(envelope(false, "VENDOR_PERMISSION_DENIED"));
        send(post("/api/v1/vendors/" + vendorId + "/members"), Map.of("email", "pema@example.com", "permissions", List.of()), pema)
                .andExpect(status().isForbidden());

        send(delete("/api/v1/vendors/" + vendorId + "/members/" + memberId), null, gita).andExpect(status().isOk());
        verify(auth).revokeRole(pema, Role.VENDOR_STAFF);
        send(get("/api/v1/vendors/" + vendorId), null, pema).andExpect(status().isNotFound());
    }

    @Test
    void thePlanDecidesWhoMayOpenStoresAndHowMany() throws Exception {
        var single = com.multivendor.marketplace.shared.kernel.tenant.Feature.MULTI_VENDOR;
        testTenant.without(single, com.multivendor.marketplace.shared.kernel.tenant.Feature.VENDOR_STAFF);
        // A single-seller marketplace: customers cannot apply; only its administrators open the store.
        send(post("/api/v1/vendors"), applyBody("Solo Shop " + UUID.randomUUID().toString().substring(0, 8), "2026-11"), UUID.randomUUID())
                .andExpect(status().isForbidden()).andExpect(envelope(false, "FEATURE_NOT_IN_PLAN"));
        UUID admin = UUID.randomUUID();
        send(post("/api/v1/vendors"), applyBody("House Store " + UUID.randomUUID().toString().substring(0, 8), "2026-11"), admin, Role.CUSTOMER, Role.ADMIN)
                .andExpect(status().isCreated());
        send(post("/api/v1/vendors/" + UUID.randomUUID() + "/members"), Map.of("email", "x@example.com", "permissions", List.of()), admin)
                .andExpect(status().isForbidden()).andExpect(envelope(false, "FEATURE_NOT_IN_PLAN"));

        // The store limit: a rejected application gives its place back.
        testTenant.reset();
        var stores = com.multivendor.marketplace.shared.kernel.tenant.Quota.MAX_VENDORS;
        testTenant.limit(stores, quotas.used(stores));
        send(post("/api/v1/vendors"), applyBody("Too Many " + UUID.randomUUID().toString().substring(0, 8), "2026-11"), UUID.randomUUID())
                .andExpect(status().isUnprocessableContent()).andExpect(envelope(false, "QUOTA_EXCEEDED"));
        testTenant.limit(stores, quotas.used(stores) + 1);
        String vendorId = apply(UUID.randomUUID(), "Just Fits " + UUID.randomUUID().toString().substring(0, 8));
        send(post("/api/v1/admin/vendors/" + vendorId + "/review"), Map.of("decision", "REJECT", "reason", "Not a fit."),
                UUID.randomUUID(), Role.MODERATOR).andExpect(status().isOk());
        apply(UUID.randomUUID(), "Next In Line " + UUID.randomUUID().toString().substring(0, 8));
    }

    @Test
    void storeDirectoryPagesWithCursorsWithoutGapsOrRepeats() throws Exception {
        for (int i = 0; i < 5; i++) {
            activeVendor(UUID.randomUUID(), "Directory Store " + i);
        }
        Set<String> seen = new HashSet<>();
        String cursor = null;
        int pages = 0;
        do {
            var request = get("/api/v1/stores").param("q", "Directory Store").param("size", "2");
            if (cursor != null) {
                request.param("cursor", cursor);
            }
            JsonNode page = data(mvc.perform(request).andExpect(status().isOk()).andExpect(envelope(true, "SUCCESS")));
            page.get("content").forEach(store -> assertThat(seen.add(store.get("id").asString())).isTrue());
            cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").asString();
            pages++;
        } while (cursor != null);
        assertThat(seen).hasSize(5);
        assertThat(pages).isEqualTo(3);

        mvc.perform(get("/api/v1/stores").param("cursor", "not-a-cursor"))
                .andExpect(status().isBadRequest()).andExpect(envelope(false, "VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("cursor"));
        mvc.perform(get("/api/v1/stores").param("size", "500"))
                .andExpect(status().isBadRequest()).andExpect(envelope(false, "VALIDATION_FAILED"));
    }

    @Test
    void suspensionAndTerminationFollowTheLifeCycle() throws Exception {
        UUID owner = UUID.randomUUID();
        String vendorId = activeVendor(owner, "Sanction Test Shop");
        send(post("/api/v1/admin/vendors/" + vendorId + "/suspend"), Map.of("reason", "Investigation"), moderator, Role.MODERATOR)
                .andExpect(status().isForbidden());
        send(post("/api/v1/admin/vendors/" + vendorId + "/suspend"), Map.of("reason", "Investigation"), admin, Role.ADMIN)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("SUSPENDED"));
        send(post("/api/v1/admin/vendors/" + vendorId + "/terminate"), Map.of("reason", "Repeated violations"), admin, Role.ADMIN)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("TERMINATED"));
        verify(auth).revokeRole(owner, Role.VENDOR_OWNER);
        send(post("/api/v1/admin/vendors/" + vendorId + "/reinstate"), Map.of("reason", "Oops"), admin, Role.ADMIN)
                .andExpect(status().isConflict()).andExpect(envelope(false, "INVALID_STATUS_TRANSITION"));
    }

    @Test
    void internalApiIsForServicesWithTheRightScope() throws Exception {
        UUID owner = UUID.randomUUID();
        String vendorId = activeVendor(owner, "Internal Check Shop");
        mvc.perform(get("/internal/v1/vendors/" + vendorId).header(HttpHeaders.AUTHORIZATION, "Bearer " + VendorTestSupport.userToken(owner)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/internal/v1/vendors/" + vendorId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + VendorTestSupport.serviceToken("order-service", "internal")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/internal/v1/vendors/" + vendorId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + VendorTestSupport.serviceToken("catalog-service", "internal vendor.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sellable").value(true));
        // Payout details only for finance-service's scope, and never the full account number.
        mvc.perform(get("/internal/v1/vendors/" + vendorId + "/payout-profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + VendorTestSupport.serviceToken("catalog-service", "internal vendor.read")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/internal/v1/vendors/" + vendorId + "/payout-profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + VendorTestSupport.serviceToken("finance-service", "internal vendor.payouts")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.changePending").value(false))
                .andExpect(jsonPath("$.data.account.maskedNumber").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.matchesPattern(".*[0-9]{5,}.*"))));
        mvc.perform(get("/internal/v1/vendors/" + vendorId + "/members/" + owner)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + VendorTestSupport.serviceToken("catalog-service", "internal vendor.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("OWNER"));
        // Who to tell about orders: members holding MANAGE_ORDERS (the owner holds every permission).
        mvc.perform(get("/internal/v1/vendors/" + vendorId + "/members").param("permission", "MANAGE_ORDERS")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + VendorTestSupport.serviceToken("communication-service", "internal vendor.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].userId").value(owner.toString()));
        // The approval was announced for the owner, with the store's name.
        String announced = jdbc.sql("select payload::text from outbox_events where event_type = 'vendor.status-changed' and aggregate_id = ? order by occurred_at desc limit 1")
                .param(vendorId).query(String.class).single();
        org.assertj.core.api.Assertions.assertThat(announced).contains(owner.toString(), "\"to\": \"ACTIVE\"", "Internal Check Shop");
    }

    /** Each vendor.status-changed event for the vendor, oldest first, as "from>to". */
    private List<String> statusAnnouncements(String vendorId) {
        return jdbc.sql("""
                        select coalesce(payload->>'from', 'null') || '>' || (payload->>'to') from outbox_events
                        where event_type = 'vendor.status-changed' and aggregate_id = ? order by occurred_at, id""")
                .param(vendorId).query(String.class).list();
    }

    @Test
    void historyTablesAreAppendOnly() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.sql("delete from vendor_status_history").update())
                .hasMessageContaining("append-only");
    }

    @Test
    void failedGrantLeavesTheVendorUnchanged() throws Exception {
        UUID owner = UUID.randomUUID();
        String vendorId = apply(owner, "Grant Failure Shop");
        verifiedPayout(vendorId, owner);
        org.mockito.BDDMockito.willThrow(new com.multivendor.marketplace.shared.kernel.error.BusinessException(
                        com.multivendor.marketplace.shared.kernel.error.CommonErrorCode.SERVICE_UNAVAILABLE))
                .given(auth).grantRole(eq(owner), eq(Role.VENDOR_OWNER));
        send(post("/api/v1/admin/vendors/" + vendorId + "/review"), Map.of("decision", "APPROVE"), moderator, Role.MODERATOR)
                .andExpect(status().isServiceUnavailable()).andExpect(envelope(false, "SERVICE_UNAVAILABLE"));
        String status = jdbc.sql("select status from vendors where id = ?::uuid").param(vendorId).query(String.class).single();
        assertThat(status).isEqualTo("PENDING_REVIEW");
        verify(auth, never()).revokeRole(any(), any());
    }

    // ---- helpers ------------------------------------------------------------------------------------

    @Test
    void rolesAndDirectPermissionsAddUpLikeARoleSystem() throws Exception {
        UUID gita = UUID.randomUUID();
        String vendorId = activeVendor(gita, "Roles Store " + suffix());
        String team = "/api/v1/vendors/" + vendorId;
        UUID pema = UUID.randomUUID();
        given(auth.findByEmail("pema-roles@example.com")).willReturn(Optional.of(user(pema, "pema-roles@example.com")));

        String clerk = data(send(post(team + "/roles"), role("Warehouse clerk", "MANAGE_INVENTORY", "RECEIVE_TRANSFERS"), gita)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.holders").value(0))
                .andExpect(jsonPath("$.data.effectivePermissions").value(hasItem("VIEW_TRANSFERS")))).get("id").asString();
        send(post(team + "/roles"), role("warehouse CLERK", "VIEW_ORDERS"), gita)
                .andExpect(status().isConflict()).andExpect(envelope(false, "ROLE_NAME_TAKEN"));
        send(post(team + "/roles"), role("Banker", "MANAGE_PAYOUTS"), gita)
                .andExpect(status().isUnprocessableContent()).andExpect(envelope(false, "PERMISSION_NOT_ASSIGNABLE"));
        send(post(team + "/roles"), role("Nothing"), gita).andExpect(status().isBadRequest());

        // A role plus a direct permission: the member may do the union, with what it implies.
        String pemaId = data(send(post(team + "/members"), Map.of("email", "pema-roles@example.com", "roleIds", List.of(clerk),
                "permissions", List.of("VIEW_ORDERS")), gita)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.roles[0].name").value("Warehouse clerk"))
                .andExpect(jsonPath("$.data.permissions", hasSize(1)))
                .andExpect(jsonPath("$.data.effectivePermissions").value(hasItem("VIEW_INVENTORY")))
                .andExpect(jsonPath("$.data.effectivePermissions").value(hasItem("RECEIVE_TRANSFERS")))
                .andExpect(jsonPath("$.data.effectivePermissions").value(hasItem("VIEW_ORDERS")))).get("id").asString();
        // Other services see only the effective names.
        String internal = "/internal/v1/vendors/" + vendorId + "/members/" + pema;
        String vendorRead = "Bearer " + VendorTestSupport.serviceToken("catalog-service", "internal vendor.read");
        mvc.perform(get(internal).header(HttpHeaders.AUTHORIZATION, vendorRead)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.permissions").value(hasItem("VIEW_TRANSFERS")))
                .andExpect(jsonPath("$.data.permissions").value(org.hamcrest.Matchers.not(hasItem("MANAGE_TRANSFERS"))));
        send(get("/api/v1/vendors/mine"), null, pema).andExpect(jsonPath("$.data[0].permissions").value(hasItem("VIEW_INVENTORY")));

        // Changing the role changes what its holders may do, at once.
        send(put(team + "/roles/" + clerk), role("Warehouse clerk", "MANAGE_INVENTORY", "RECEIVE_TRANSFERS", "MANAGE_TRANSFERS"), gita)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.holders").value(1));
        mvc.perform(get(internal).header(HttpHeaders.AUTHORIZATION, vendorRead))
                .andExpect(jsonPath("$.data.permissions").value(hasItem("MANAGE_TRANSFERS")));

        // A role in use cannot be deleted; once nobody holds it, it can.
        send(delete(team + "/roles/" + clerk), null, gita).andExpect(status().isConflict()).andExpect(envelope(false, "ROLE_IN_USE"));
        send(put(team + "/members/" + pemaId + "/permissions"), Map.of("permissions", List.of("VIEW_ORDERS")), gita)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.roles", hasSize(0)));
        mvc.perform(get("/internal/v1/vendors/" + vendorId + "/members").param("permission", "VIEW_INVENTORY")
                        .header(HttpHeaders.AUTHORIZATION, vendorRead))
                .andExpect(jsonPath("$.data", hasSize(1))).andExpect(jsonPath("$.data[0].role").value("OWNER"));
        send(delete(team + "/roles/" + clerk), null, gita).andExpect(status().isOk());
        send(get(team + "/roles"), null, gita).andExpect(jsonPath("$.data", hasSize(0)));
    }

    @Test
    void delegatedStaffManagersOnlyHandOutWhatTheyHold() throws Exception {
        UUID gita = UUID.randomUUID();
        String vendorId = activeVendor(gita, "Delegation Store " + suffix());
        String team = "/api/v1/vendors/" + vendorId;
        UUID lead = registered("lead"), clerk = registered("clerk"), senior = registered("senior");
        String leadId = addMember(vendorId, gita, "lead", "MANAGE_STAFF", "MANAGE_ORDERS");

        // The lead can give only what they hold (VIEW_ORDERS comes with MANAGE_ORDERS).
        send(post(team + "/members"), Map.of("email", email("clerk"), "permissions", List.of("MANAGE_INVENTORY")), lead)
                .andExpect(status().isForbidden()).andExpect(envelope(false, "PERMISSION_NOT_HELD"));
        send(post(team + "/roles"), role("Cataloguer", "MANAGE_PRODUCTS"), lead)
                .andExpect(status().isForbidden()).andExpect(envelope(false, "PERMISSION_NOT_HELD"));
        String packer = data(send(post(team + "/roles"), role("Packer", "VIEW_ORDERS"), lead).andExpect(status().isCreated())).get("id").asString();
        String clerkId = data(send(post(team + "/members"), Map.of("email", email("clerk"), "roleIds", List.of(packer), "permissions", List.of()), lead)
                .andExpect(status().isCreated())).get("id").asString();
        send(post(team + "/members"), Map.of("email", email("clerk"), "permissions", List.of("MANAGE_PAYOUTS")), lead)
                .andExpect(status().isUnprocessableContent()).andExpect(envelope(false, "PERMISSION_NOT_ASSIGNABLE"));

        // Not their own access, not the owner, not someone who holds more than they do.
        send(put(team + "/members/" + leadId + "/permissions"), Map.of("permissions", List.of("MANAGE_STAFF", "MANAGE_ORDERS", "MANAGE_PRODUCTS")), lead)
                .andExpect(status().isUnprocessableContent()).andExpect(envelope(false, "OWN_MEMBERSHIP_LOCKED"));
        String ownerId = data(send(get(team + "/members"), null, lead).andExpect(status().isOk())).get(0).get("id").asString();
        send(delete(team + "/members/" + ownerId), null, lead).andExpect(status().isUnprocessableContent())
                .andExpect(envelope(false, "OWNER_MEMBERSHIP_LOCKED"));
        String seniorId = addMember(vendorId, gita, "senior", "MANAGE_PRODUCTS");
        send(delete(team + "/members/" + seniorId), null, lead).andExpect(status().isForbidden()).andExpect(envelope(false, "PERMISSION_NOT_HELD"));
        send(put(team + "/members/" + clerkId + "/permissions"), Map.of("permissions", List.of("MANAGE_ORDERS")), lead).andExpect(status().isOk());
        send(delete(team + "/members/" + clerkId), null, lead).andExpect(status().isOk());
        // Owner-only areas stay the owner's.
        send(get(team + "/payout-accounts"), null, lead).andExpect(status().isForbidden());

        // Taking MANAGE_STAFF away ends the delegation at once.
        send(put(team + "/members/" + leadId + "/permissions"), Map.of("permissions", List.of("MANAGE_ORDERS")), gita).andExpect(status().isOk());
        send(get(team + "/members"), null, lead).andExpect(status().isForbidden()).andExpect(envelope(false, "VENDOR_PERMISSION_DENIED"));
        assertThat(clerk).isNotEqualTo(senior);
    }

    @Test
    void invitationsBringInPeopleWithoutAnAccountOnceAndOnlyForThem() throws Exception {
        UUID gita = UUID.randomUUID();
        String vendorId = activeVendor(gita, "Invite Store " + suffix());
        String team = "/api/v1/vendors/" + vendorId;
        String newbie = "newbie-" + suffix() + "@example.com";
        given(auth.findByEmail(any())).willReturn(Optional.empty());
        var sent = org.mockito.ArgumentCaptor.forClass(com.multivendor.marketplace.vendor.client.InvitationMailApi.StoreTeamInvitation.class);

        send(post(team + "/invitations"), Map.of("email", newbie, "permissions", List.of("MANAGE_ORDERS")), gita)
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.status").value("PENDING"));
        send(post(team + "/invitations"), Map.of("email", newbie.toUpperCase(), "permissions", List.of("VIEW_ORDERS")), gita)
                .andExpect(status().isConflict()).andExpect(envelope(false, "INVITATION_ALREADY_PENDING"));
        verify(mail).storeTeam(sent.capture());
        String token = sent.getValue().token();
        assertThat(jdbc.sql("select count(*) from vendor_invitations where token_hash = :t").param("t", token).query(Long.class).single()).isZero();

        // Anyone with the link sees the store and a masked email; joining needs the invited account.
        String preview = "/api/v1/vendor-invitations/preview";
        mvc.perform(post(preview).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("token", token))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.email").value("n***@example.com"))
                .andExpect(jsonPath("$.data.permissions").value(hasItem("VIEW_ORDERS")));
        mvc.perform(post("/api/v1/vendor-invitations/accept").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token", token)))).andExpect(status().isUnauthorized());
        send(post("/api/v1/vendor-invitations/accept"), Map.of("token", token), UUID.randomUUID())
                .andExpect(status().isForbidden()).andExpect(envelope(false, "INVITATION_EMAIL_MISMATCH"));

        // The invited person signs up and accepts; a double click joins once.
        UUID person = UUID.randomUUID();
        given(auth.getUser(person)).willReturn(user(person, newbie));
        var pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        var start = new java.util.concurrent.CountDownLatch(1);
        List<java.util.concurrent.Future<String>> accepts = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            accepts.add(pool.submit(() -> {
                start.await();
                return data(send(post("/api/v1/vendor-invitations/accept"), Map.of("token", token), person)
                        .andExpect(status().isOk())).get("id").asString();
            }));
        }
        start.countDown();
        Set<String> memberIds = new HashSet<>();
        for (var f : accepts) {
            memberIds.add(f.get());
        }
        pool.shutdown();
        assertThat(memberIds).hasSize(1);
        send(post("/api/v1/vendor-invitations/accept"), Map.of("token", token), person).andExpect(jsonPath("$.data.vendorId").value(vendorId));
        verify(auth, org.mockito.Mockito.atLeastOnce()).grantRole(person, Role.VENDOR_STAFF);
        send(get("/api/v1/vendors/mine"), null, person).andExpect(jsonPath("$.data[0].permissions").value(hasItem("MANAGE_ORDERS")));
        mvc.perform(post(preview).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("token", token))))
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"));

        // An email that cannot be sent leaves no invitation behind.
        String late = "late-" + suffix() + "@example.com";
        org.mockito.BDDMockito.willThrow(new com.multivendor.marketplace.shared.kernel.error.BusinessException(
                com.multivendor.marketplace.shared.kernel.error.CommonErrorCode.SERVICE_UNAVAILABLE)).given(mail).storeTeam(any());
        send(post(team + "/invitations"), Map.of("email", late, "permissions", List.of("VIEW_ORDERS")), gita)
                .andExpect(status().isServiceUnavailable());
        assertThat(jdbc.sql("select count(*) from vendor_invitations where email = :e").param("e", late).query(Long.class).single()).isZero();
        org.mockito.Mockito.reset(mail);

        // Resending at once is refused; withdrawing stops the link; an expired one can be replaced.
        String lateId = data(send(post(team + "/invitations"), Map.of("email", late, "permissions", List.of("VIEW_ORDERS")), gita)
                .andExpect(status().isCreated())).get("id").asString();
        send(post(team + "/invitations/" + lateId + "/resend"), null, gita).andExpect(status().isTooManyRequests());
        verify(mail).storeTeam(sent.capture());
        String lateToken = sent.getValue().token();
        jdbc.sql("update vendor_invitations set expires_at = now() - interval '1 minute' where id = :id").param("id", UUID.fromString(lateId)).update();
        send(post("/api/v1/vendor-invitations/accept"), Map.of("token", lateToken), person)
                .andExpect(status().isConflict()).andExpect(envelope(false, "INVITATION_EXPIRED"));
        send(get(team + "/invitations"), null, gita).andExpect(jsonPath("$.data[0].status").value("EXPIRED"));
        String againId = data(send(post(team + "/invitations"), Map.of("email", late, "permissions", List.of("VIEW_ORDERS")), gita)
                .andExpect(status().isCreated())).get("id").asString();
        send(delete(team + "/invitations/" + againId), null, gita).andExpect(status().isOk());
        send(delete(team + "/invitations/" + againId), null, gita).andExpect(status().isConflict()).andExpect(envelope(false, "INVITATION_NOT_PENDING"));
        send(post(team + "/invitations/" + againId + "/resend"), null, gita).andExpect(status().isConflict());
    }

    @Test
    void anInvitationLapsesWhenItsSenderCanNoLongerGiveIt() throws Exception {
        UUID gita = UUID.randomUUID();
        String vendorId = activeVendor(gita, "Lapse Store " + suffix());
        String team = "/api/v1/vendors/" + vendorId;
        UUID lead = registered("lapse-lead");
        String leadId = addMember(vendorId, gita, "lapse-lead", "MANAGE_STAFF", "MANAGE_ORDERS");
        String friend = "friend-" + suffix() + "@example.com";
        given(auth.findByEmail(friend)).willReturn(Optional.empty());
        var sent = org.mockito.ArgumentCaptor.forClass(com.multivendor.marketplace.vendor.client.InvitationMailApi.StoreTeamInvitation.class);
        send(post(team + "/invitations"), Map.of("email", friend, "permissions", List.of("MANAGE_ORDERS")), lead).andExpect(status().isCreated());
        verify(mail).storeTeam(sent.capture());
        send(put(team + "/members/" + leadId + "/permissions"), Map.of("permissions", List.of("VIEW_ORDERS")), gita).andExpect(status().isOk());
        UUID person = UUID.randomUUID();
        given(auth.getUser(person)).willReturn(user(person, friend));
        send(post("/api/v1/vendor-invitations/accept"), Map.of("token", sent.getValue().token()), person)
                .andExpect(status().isConflict()).andExpect(envelope(false, "INVITATION_NOT_PENDING"));
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private static Map<String, Object> role(String name, String... permissions) {
        return Map.of("name", name, "permissions", List.of(permissions));
    }

    private final Map<String, String> emails = new java.util.concurrent.ConcurrentHashMap<>();

    private String email(String who) {
        return emails.computeIfAbsent(who, w -> w + "-" + suffix() + "@example.com");
    }

    /** A registered account auth-service knows by email. */
    private UUID registered(String who) {
        UUID id = UUID.randomUUID();
        given(auth.findByEmail(email(who))).willReturn(Optional.of(user(id, email(who))));
        return id;
    }

    private String addMember(String vendorId, UUID owner, String who, String... permissions) throws Exception {
        return data(send(post("/api/v1/vendors/" + vendorId + "/members"), Map.of("email", email(who), "permissions", List.of(permissions)), owner)
                .andExpect(status().isCreated())).get("id").asString();
    }

    private String apply(UUID owner, String name) throws Exception {
        return data(send(post("/api/v1/vendors"), applyBody(name, "2026-11"), owner)
                .andExpect(status().isCreated()).andExpect(envelope(true, "SUCCESS"))
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"))).get("id").asString();
    }

    private String activeVendor(UUID owner, String name) throws Exception {
        String vendorId = apply(owner, name);
        verifiedPayout(vendorId, owner);
        send(post("/api/v1/admin/vendors/" + vendorId + "/review"), Map.of("decision", "APPROVE"), moderator, Role.MODERATOR)
                .andExpect(status().isOk());
        return vendorId;
    }

    private void verifiedPayout(String vendorId, UUID owner) throws Exception {
        String accountId = data(send(post("/api/v1/vendors/" + vendorId + "/payout-accounts"),
                Map.of("method", "ESEWA", "accountName", "Owner", "accountNumber", "9812345678"), owner)
                .andExpect(status().isCreated())).get("id").asString();
        send(post("/api/v1/admin/vendors/" + vendorId + "/payout-accounts/" + accountId + "/verify"), null, finance, Role.FINANCE)
                .andExpect(status().isOk());
    }

    private long auditCount(String vendorId, String action) {
        return jdbc.sql("select count(*) from audit_log where entity_id = ? and action = ?").params(vendorId, action)
                .query(Long.class).single();
    }

    private static Map<String, Object> applyBody(String name, String agreementVersion) {
        return Map.of("application", applicationBody(name), "agreementVersion", agreementVersion, "acceptAgreement", true);
    }

    private static Map<String, Object> applicationBody(String name) {
        return Map.of("businessName", name, "ownerName", "Gita Tamang", "contactEmail", "gita@example.com",
                "contactPhone", "+9779812345678", "businessAddress", "Thamel, Kathmandu",
                "pickupAddress", "Thamel, Kathmandu", "registrationNumber", "REG-12345", "categories", List.of("HANDICRAFTS"));
    }

    private static AuthUser user(UUID id, String email) {
        return new AuthUser(id, email, "Test User", "ACTIVE", List.of("CUSTOMER"));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body, UUID user, Role... roles) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + VendorTestSupport.userToken(user, roles));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private JsonNode data(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString()).get("data");
    }
}
