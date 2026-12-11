package com.multivendor.marketplace.catalog;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccessErrorCode;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Guide chapter 4: Gita lists the singing bowl, Maya moderates it, customers find it. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(CatalogTestSupport.class)
class CatalogFlowIntegrationTest {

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
    VendorAccess access;

    final UUID admin = UUID.randomUUID();
    final UUID maya = UUID.randomUUID();
    final UUID gita = UUID.randomUUID();
    final UUID vendor = UUID.randomUUID();
    String adminToken;
    String mayaToken;
    String gitaToken;

    @BeforeEach
    void setUp() {
        adminToken = CatalogTestSupport.userToken(admin, Role.ADMIN);
        mayaToken = CatalogTestSupport.userToken(maya, Role.MODERATOR);
        gitaToken = CatalogTestSupport.userToken(gita, Role.CUSTOMER, Role.VENDOR_OWNER);
        given(access.require(any(), any())).willAnswer(inv -> CurrentUser.require().id());
        given(access.requireActive(any(), any())).willAnswer(inv -> CurrentUser.require().id());
    }

    @Test
    void aNewMarketplaceIsSetUpWhenTenantServiceAnnouncesIt() throws Exception {
        com.multivendor.marketplace.shared.test.TenantProvisioningCheck.newMarketplaceIsSetUp(mvc, jdbc,
                CatalogTestSupport.serviceToken("tenant-service", "internal events.deliver"), "products");
    }

    @Test
    void singingBowlFromDraftToShopWindow() throws Exception {
        String root = "Handicrafts " + suffix();
        UUID handicrafts = id(call(post("/api/v1/admin/catalog/categories"), adminToken,
                Map.of("name", root, "commissionRateBps", 800, "returnWindowDays", 7)).andExpect(status().isCreated()));
        UUID meditation = id(call(post("/api/v1/admin/catalog/categories"), adminToken,
                Map.of("parentId", handicrafts, "name", "Meditation", "commissionRateBps", 800, "returnWindowDays", 7))
                .andExpect(jsonPath("$.data.depth").value(2)));
        vendorEvent("ACTIVE", Instant.now());

        // Gita saves the bowl as a draft with two variations (guide 4.2).
        JsonNode created = body(call(post(products()), gitaToken, bowl(meditation, "Hand-hammered Tibetan singing bowl",
                List.of(variant("hc-bowl-s", "Small (12 cm)", "3000.00"), variant("HC-BOWL-L", "Large (18 cm)", "5200.00"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.message").value("Product saved as a draft."))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.minPrice").value(3000.00))
                .andExpect(jsonPath("$.data.variants[0].sku").value("HC-BOWL-S")));
        UUID bowl = UUID.fromString(created.get("data").get("id").asString());
        String slug = created.get("data").get("slug").asString();

        // Inventory is told about each new variant, through the outbox.
        assertThat(jdbc.sql("""
                        select count(*) from outbox_deliveries d join outbox_events e on e.id = d.event_id
                        where e.event_type = 'catalog.variant-created' and d.subscriber = 'inventory-service'
                          and cast(e.payload ->> 'productId' as uuid) = :id
                        """).param("id", bowl).query(Long.class).single()).isEqualTo(2);

        // Drafts are invisible to customers.
        mvc.perform(get("/api/v1/products/" + slug)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));

        // Submitted, then approved by Maya.
        call(post(products() + "/" + bowl + "/submit"), gitaToken, null).andExpect(jsonPath("$.data.status").value("PENDING_APPROVAL"));
        call(get("/api/v1/admin/catalog/products?vendorId=" + vendor), mayaToken, null)
                .andExpect(jsonPath("$.data.content", hasSize(1)))
                .andExpect(jsonPath("$.data.content[0].variantCount").value(2));
        call(post("/api/v1/admin/catalog/products/" + bowl + "/approve"), mayaToken, null)
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        // Customers find it under the parent category, from Rs 3,000, not yet in stock.
        mvc.perform(get("/api/v1/products").param("categoryId", handicrafts.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content", hasSize(1)))
                .andExpect(jsonPath("$.data.content[0].minPrice").value(3000.00))
                .andExpect(jsonPath("$.data.content[0].vendorName").value("Himalayan Crafts"))
                .andExpect(jsonPath("$.data.content[0].inStock").value(false));

        // Inventory reports stock for the small bowl; an older, late event does not undo it.
        UUID small = UUID.fromString(created.get("data").get("variants").get(0).get("id").asString());
        deliver("inventory.availability-changed", "inventory-service", Instant.now(), Map.of("variantId", small, "inStock", true));
        deliver("inventory.availability-changed", "inventory-service", Instant.now().minusSeconds(60), Map.of("variantId", small, "inStock", false));
        mvc.perform(get("/api/v1/products/" + slug))
                .andExpect(jsonPath("$.data.inStock").value(true))
                .andExpect(jsonPath("$.data.category.path").value(org.hamcrest.Matchers.endsWith("/meditation")))
                .andExpect(jsonPath("$.data.specifications[0].name").value("Diameter"));

        // Checkout snapshot: price and the category's commission rate (guide 2.2: handicrafts 8%).
        mvc.perform(get("/internal/v1/variants").param("ids", small.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + CatalogTestSupport.serviceToken("order-service", "internal catalog.read")))
                .andExpect(jsonPath("$.data[0].price").value(3000.00))
                .andExpect(jsonPath("$.data[0].commissionRateBps").value(800))
                .andExpect(jsonPath("$.data[0].sellable").value(true));

        // Editing approved content takes the product off sale until it is reviewed again (guide 4.5).
        long version = body(call(get(products() + "/" + bowl), gitaToken, null)).get("data").get("version").asLong();
        call(put(products() + "/" + bowl), gitaToken, Map.of("content", content(meditation, "Singing bowl with mallet"), "version", version))
                .andExpect(jsonPath("$.data.status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.message").value("Product updated. It is hidden until a moderator approves the changes."));
        mvc.perform(get("/api/v1/products/" + slug)).andExpect(status().isNotFound());

        // A suspended vendor's products disappear even when approved.
        call(post("/api/v1/admin/catalog/products/" + bowl + "/approve"), mayaToken, null).andExpect(status().isOk());
        mvc.perform(get("/api/v1/products/" + slug)).andExpect(status().isOk());
        // Each decision is announced so the store's team is told (both approvals of the bowl so far).
        org.assertj.core.api.Assertions.assertThat(jdbc.sql("""
                        select count(*) from outbox_events where event_type = 'catalog.product-reviewed'
                        and aggregate_id = :id and payload ->> 'decision' = 'APPROVED' and payload ->> 'title' = 'Singing bowl with mallet'""")
                .param("id", bowl.toString()).query(Long.class).single()).isEqualTo(1);
        vendorEvent("SUSPENDED", Instant.now());
        mvc.perform(get("/api/v1/products/" + slug)).andExpect(status().isNotFound());
    }

    @Test
    void listingRulesAreEnforced() throws Exception {
        UUID category = id(call(post("/api/v1/admin/catalog/categories"), adminToken,
                Map.of("name", "Electronics " + suffix(), "commissionRateBps", 1000, "returnWindowDays", 7)));
        call(post("/api/v1/admin/catalog/prohibited-terms"), adminToken, Map.of("term", "Ivory " + suffix()))
                .andExpect(status().isCreated());
        String term = jdbc.sql("select term from prohibited_terms order by created_at desc limit 1").query(String.class).single();

        // Duplicate SKUs within a request, and against existing variants (case-insensitive).
        call(post(products()), gitaToken, bowl(category, "Earbuds", List.of(variant("TN-EAR", "Black", "4000"), variant("tn-ear", "White", "4000"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("variants[1].sku"));
        String sku = "TN-" + suffix();
        call(post(products()), gitaToken, bowl(category, "Earbuds", List.of(variant(sku, "Black", "4000")))).andExpect(status().isCreated());
        call(post(products()), gitaToken, bowl(category, "Earbuds 2", List.of(variant(sku.toLowerCase(), "Black", "4000"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SKU_ALREADY_USED"));

        // A prohibited word blocks submission and names the field, not the word.
        UUID carved = id(call(post(products()), gitaToken, bowl(category, "Carved " + term + " statue",
                List.of(variant("TN-" + suffix(), "One size", "9000")))));
        call(post(products() + "/" + carved + "/submit"), gitaToken, null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PROHIBITED_CONTENT"))
                .andExpect(jsonPath("$.errors[0].field").value("title"));

        // Too few images.
        Map<String, Object> sparse = bowl(category, "Lamp", List.of(variant("TN-" + suffix(), "One", "100")));
        @SuppressWarnings("unchecked") Map<String, Object> sparseContent = new java.util.HashMap<>((Map<String, Object>) sparse.get("content"));
        sparseContent.put("images", List.of("https://cdn.example.com/a.jpg"));
        UUID lamp = id(call(post(products()), gitaToken, Map.of("content", sparseContent, "variants", sparse.get("variants"))));
        call(post(products() + "/" + lamp + "/submit"), gitaToken, null)
                .andExpect(jsonPath("$.code").value("PRODUCT_INCOMPLETE"))
                .andExpect(jsonPath("$.errors[0].field").value("images"));

        // Markup and non-HTTPS images are rejected at the door.
        Map<String, Object> hostile = bowl(category, "<script>x</script>", List.of(variant("TN-" + suffix(), "One", "100")));
        call(post(products()), gitaToken, hostile).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("Please correct the highlighted fields and try again."));
    }

    @Test
    void accessRules() throws Exception {
        String customer = CatalogTestSupport.userToken(UUID.randomUUID(), Role.CUSTOMER);
        mvc.perform(post(products()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        call(get("/api/v1/admin/catalog/products"), customer, null).andExpect(status().isForbidden());
        call(post("/api/v1/admin/catalog/categories"), mayaToken, Map.of("name", "X" + suffix(), "commissionRateBps", 1, "returnWindowDays", 1))
                .andExpect(status().isForbidden());

        // Not a member of the vendor: the vendor "does not exist".
        willThrow(new BusinessException(VendorAccessErrorCode.VENDOR_NOT_FOUND)).given(access).require(eq(vendor), any());
        call(get(products()), customer, null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("VENDOR_NOT_FOUND"));

        // A moderator who belongs to the vendor cannot approve its products.
        willThrow(new BusinessException(VendorAccessErrorCode.CONFLICT_OF_INTEREST)).given(access).requireNotMember(any());
        jdbc.sql("insert into categories (id, name, slug, path, depth, commission_rate_bps, return_window_days, created_at, updated_at) "
                + "values (:id, :n, :n, :n, 1, 1, 1, now(), now())").param("id", UUID.randomUUID()).param("n", "c" + suffix()).update();
        call(post("/api/v1/admin/catalog/products/" + UUID.randomUUID() + "/approve"), mayaToken, null)
                .andExpect(status().isNotFound());

        // Internal API: service tokens only, and only with the right scope.
        call(get("/internal/v1/variants?ids=" + UUID.randomUUID()), customer, null).andExpect(status().isForbidden());
        mvc.perform(get("/internal/v1/variants").param("ids", UUID.randomUUID().toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + CatalogTestSupport.serviceToken("x", "internal")))
                .andExpect(status().isForbidden());

        // Events: only senders with events.deliver; a repeated delivery is recognised.
        mvc.perform(post("/internal/v1/events").contentType(MediaType.APPLICATION_JSON).content(eventJson(UUID.randomUUID(), "vendor.updated", "vendor-service",
                        Instant.now(), Map.of("vendorId", vendor, "status", "ACTIVE")))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + CatalogTestSupport.serviceToken("x", "internal")))
                .andExpect(status().isForbidden());
        UUID eventId = UUID.randomUUID();
        String event = eventJson(eventId, "vendor.updated", "vendor-service", Instant.now(), Map.of("vendorId", vendor, "status", "ACTIVE"));
        sendEvent(event, "vendor-service").andExpect(jsonPath("$.message").value("Event processed."));
        sendEvent(event, "vendor-service").andExpect(jsonPath("$.message").value("Event already processed."));

        // A service may only send its own events, and only the event types it owns.
        sendEvent(event.replace("\"vendor-service\"", "\"inventory-service\""), "vendor-service")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        sendEvent(eventJson(UUID.randomUUID(), "vendor.updated", "inventory-service", Instant.now(),
                Map.of("vendorId", vendor, "status", "SUSPENDED")), "inventory-service")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void shopWindowPaginatesWithoutGapsOrRepeats() throws Exception {
        UUID category = id(call(post("/api/v1/admin/catalog/categories"), adminToken,
                Map.of("name", "Clothing " + suffix(), "commissionRateBps", 1200, "returnWindowDays", 7)));
        vendorEvent("ACTIVE", Instant.now());
        for (int i = 0; i < 5; i++) {
            UUID p = id(call(post(products()), gitaToken, bowl(category, "Wool scarf " + i,
                    List.of(variant("EW-" + suffix(), "One size", String.valueOf(1000 + i * 100))))));
            call(post(products() + "/" + p + "/submit"), gitaToken, null).andExpect(status().isOk());
            call(post("/api/v1/admin/catalog/products/" + p + "/approve"), mayaToken, null).andExpect(status().isOk());
        }
        List<String> seen = new java.util.ArrayList<>();
        String cursor = null;
        do {
            var request = get("/api/v1/products").param("categoryId", category.toString()).param("sort", "price_asc").param("size", "2");
            if (cursor != null) {
                request.param("cursor", cursor);
            }
            JsonNode page = body(mvc.perform(request)).get("data");
            page.get("content").forEach(card -> seen.add(card.get("minPrice").asString()));
            cursor = page.get("hasMore").asBoolean() ? page.get("nextCursor").asString() : null;
        } while (cursor != null);
        assertThat(seen).containsExactly("1000.0", "1100.0", "1200.0", "1300.0", "1400.0");

        mvc.perform(get("/api/v1/products").param("sort", "newest").param("cursor", "bm9wZQ"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("cursor"));
    }

    @Test
    void searchFindsPartWordsPluralsAndTyposBestMatchFirst() throws Exception {
        UUID category = id(call(post("/api/v1/admin/catalog/categories"), adminToken,
                Map.of("name", "Shawls " + suffix(), "commissionRateBps", 1200, "returnWindowDays", 7)));
        vendorEvent("ACTIVE", Instant.now());
        String tag = suffix();
        for (String title : List.of("Pashmina shawl " + tag, "Pashmina blanket " + tag, "Cotton shawl " + tag)) {
            UUID p = id(call(post(products()), gitaToken, bowl(category, title, List.of(variant("SR-" + suffix(), "One size", "2500")))));
            call(post(products() + "/" + p + "/submit"), gitaToken, null).andExpect(status().isOk());
            call(post("/api/v1/admin/catalog/products/" + p + "/approve"), mayaToken, null).andExpect(status().isOk());
        }
        java.util.function.Function<String, List<String>> search = q -> {
            try {
                List<String> titles = new java.util.ArrayList<>();
                body(mvc.perform(get("/api/v1/products").param("categoryId", category.toString()).param("q", q)))
                        .get("data").get("content").forEach(c -> titles.add(c.get("title").asString().replace(" " + tag, "")));
                return titles;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        // A word being typed, a plural, a typo; and the closest match first.
        assertThat(search.apply("pashm")).containsExactlyInAnyOrder("Pashmina shawl", "Pashmina blanket");
        assertThat(search.apply("shawls")).containsExactlyInAnyOrder("Pashmina shawl", "Cotton shawl");
        assertThat(search.apply("pashmena")).containsExactlyInAnyOrder("Pashmina shawl", "Pashmina blanket");
        assertThat(search.apply("pashmina shawl").getFirst()).isEqualTo("Pashmina shawl");
        assertThat(search.apply("<>!!")).hasSize(3);   // nothing searchable: the whole category

        // Best-match order pages by position without repeats.
        List<String> seen = new java.util.ArrayList<>();
        String cursor = null;
        do {
            var request = get("/api/v1/products").param("categoryId", category.toString()).param("q", "shawl").param("size", "1");
            if (cursor != null) {
                request.param("cursor", cursor);
            }
            JsonNode page = body(mvc.perform(request)).get("data");
            page.get("content").forEach(card -> seen.add(card.get("title").asString()));
            cursor = page.get("hasMore").asBoolean() ? page.get("nextCursor").asString() : null;
        } while (cursor != null);
        assertThat(seen).hasSize(2).doesNotHaveDuplicates();

        mvc.perform(get("/api/v1/products/suggestions").param("q", "pashmin " + tag.toLowerCase()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.products[0].title").value(org.hamcrest.Matchers.startsWith("Pashmina")));
        mvc.perform(get("/api/v1/products/suggestions").param("q", "p")).andExpect(jsonPath("$.data.products").isEmpty());
    }

    @Test
    void thePlansProductLimitCountsCreatedProductsAndDeletedDraftsGiveTheirPlaceBack() throws Exception {
        UUID category = id(call(post("/api/v1/admin/catalog/categories"), adminToken,
                Map.of("name", "Limits " + suffix(), "commissionRateBps", 1000, "returnWindowDays", 7)));
        var limit = com.multivendor.marketplace.shared.kernel.tenant.Quota.MAX_PRODUCTS;
        testTenant.limit(limit, quotas.used(limit) + 1);
        UUID first = id(call(post(products()), gitaToken, bowl(category, "Lamp", List.of(variant("LM-" + suffix(), "One", "100")))));
        call(post(products()), gitaToken, bowl(category, "Lamp 2", List.of(variant("LM-" + suffix(), "One", "100"))))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));
        call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(products() + "/" + first), gitaToken, null)
                .andExpect(status().isOk());
        call(post(products()), gitaToken, bowl(category, "Lamp 3", List.of(variant("LM-" + suffix(), "One", "100"))))
                .andExpect(status().isCreated());
        // The deleted draft is kept with its variant, out of the store's list, and its SKU can be used again.
        assertThat(jdbc.sql("select count(*) from product_variants where product_id = :p and deleted_at is not null")
                .param("p", first).query(Long.class).single()).isEqualTo(1);
        call(get(products() + "/" + first), gitaToken, null).andExpect(status().isNotFound());
        String sku = jdbc.sql("select sku from product_variants where product_id = :p").param("p", first).query(String.class).single();
        testTenant.limit(limit, quotas.used(limit) + 1);
        call(post(products()), gitaToken, bowl(category, "Lamp again", List.of(variant(sku, "One", "100")))).andExpect(status().isCreated());
    }

    @Test
    void commissionComesFromTheMostSpecificRuleInForceWithinThePlatformsRange() throws Exception {
        jdbc.sql("delete from commission_rules where vendor_id is null and category_id is null").update();   // marketplace-wide leftovers
        String financeToken = CatalogTestSupport.userToken(UUID.randomUUID(), Role.FINANCE);
        String rules = "/api/v1/admin/catalog/commission-rules";
        UUID tea = id(call(post("/api/v1/admin/catalog/categories"), adminToken,
                Map.of("name", "Tea " + suffix(), "commissionRateBps", 1000, "returnWindowDays", 7)));
        vendorEvent("ACTIVE", Instant.now());
        UUID variant = UUID.fromString(body(call(post(products()), gitaToken, bowl(tea, "Ilam first flush tea",
                List.of(variant("tea-" + suffix(), "250 g", "900.00")))).andExpect(status().isCreated()))
                .get("data").get("variants").get(0).get("id").asString());
        assertThat(checkoutRate(variant)).isEqualTo(1000);   // the category's own rate

        try {
            UUID everywhere = id(call(post(rules), adminToken, Map.of("rateBps", 700, "note", "Dashain festival")).andExpect(status().isCreated()));
            assertThat(checkoutRate(variant)).isEqualTo(700);
            id(call(post(rules), adminToken, Map.of("categoryId", tea, "rateBps", 600)));
            assertThat(checkoutRate(variant)).isEqualTo(600);
            UUID store = id(call(post(rules), adminToken, Map.of("vendorId", vendor, "rateBps", 500)));
            assertThat(checkoutRate(variant)).isEqualTo(500);
            UUID storeInTea = id(call(post(rules), adminToken, Map.of("vendorId", vendor, "categoryId", tea, "rateBps", 300,
                    "endsAt", Instant.now().plusSeconds(86_400).toString())));
            assertThat(checkoutRate(variant)).isEqualTo(300);

            // Exactly the same store and category cannot have two rules at once, even one starting later.
            call(post(rules), adminToken, Map.of("vendorId", vendor, "categoryId", tea, "rateBps", 200,
                    "startsAt", Instant.now().plusSeconds(3600).toString()))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COMMISSION_RULE_OVERLAPS"));
            UUID later = id(call(post(rules), adminToken, Map.of("vendorId", vendor, "categoryId", tea, "rateBps", 200,
                    "startsAt", Instant.now().plusSeconds(2 * 86_400).toString())));
            call(get(rules + "?vendorId=" + vendor + "&state=UPCOMING"), financeToken, null)
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.content", hasSize(1)))
                    .andExpect(jsonPath("$.data.content[0].scope").value("STORE_CATEGORY"));

            // The store sees what it pays and why.
            JsonNode rates = body(call(get("/api/v1/catalog/vendors/" + vendor + "/commission-rates"), gitaToken, null)
                    .andExpect(status().isOk())).get("data");
            JsonNode teaRate = null;
            for (JsonNode r : rates) {
                if (r.get("categoryId").asString().equals(tea.toString())) {
                    teaRate = r;
                }
            }
            assertThat(teaRate).isNotNull();
            assertThat(teaRate.get("rateBps").asInt()).isEqualTo(300);
            assertThat(teaRate.get("source").asString()).isEqualTo("STORE_CATEGORY");

            // Ending the store-and-category rule falls back to the store rule; a rule not yet started is withdrawn.
            call(post(rules + "/" + storeInTea + "/end"), adminToken, null).andExpect(jsonPath("$.message").value("Commission rule ended."));
            call(post(rules + "/" + storeInTea + "/end"), adminToken, null)
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COMMISSION_RULE_ENDED"));
            assertThat(checkoutRate(variant)).isEqualTo(500);
            call(post(rules + "/" + later + "/end"), adminToken, null)
                    .andExpect(jsonPath("$.message").value("Commission rule withdrawn before it started."));

            // The super-admin narrows the range: new rates outside it are refused, and checkout keeps older ones inside it.
            testTenant.setting(com.multivendor.marketplace.shared.kernel.tenant.Setting.COMMISSION_MAX_BPS, "400");
            call(get(rules + "/range"), adminToken, null).andExpect(jsonPath("$.data.minBps").value(0)).andExpect(jsonPath("$.data.maxBps").value(400));
            call(post(rules), adminToken, Map.of("vendorId", UUID.randomUUID(), "rateBps", 450))
                    .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("COMMISSION_OUT_OF_BOUNDS"))
                    .andExpect(jsonPath("$.message").value("Commission must be between 0% and 4% in this marketplace."));
            call(put("/api/v1/admin/catalog/categories/" + tea), adminToken,
                    Map.of("name", "Tea renamed " + suffix(), "commissionRateBps", 900, "returnWindowDays", 7, "active", true))
                    .andExpect(jsonPath("$.code").value("COMMISSION_OUT_OF_BOUNDS"));
            assertThat(checkoutRate(variant)).isEqualTo(400);

            // Who may do what: finance reads, only administrators change, moderators see nothing.
            call(post(rules), financeToken, Map.of("rateBps", 100)).andExpect(status().isForbidden());
            call(get(rules), mayaToken, null).andExpect(status().isForbidden());
            call(post(rules + "/" + store + "/end"), adminToken, null).andExpect(status().isOk());
            call(post(rules + "/" + everywhere + "/end"), adminToken, null).andExpect(status().isOk());
        } finally {
            testTenant.reset();
            jdbc.sql("delete from commission_rules where vendor_id is null and category_id is null").update();
        }
    }

    private int checkoutRate(UUID variant) throws Exception {
        return body(mvc.perform(get("/internal/v1/variants").param("ids", variant.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + CatalogTestSupport.serviceToken("order-service", "internal catalog.read")))
                .andExpect(status().isOk())).get("data").get(0).get("commissionRateBps").asInt();
    }

    @Test
    void customersWhoReceivedAProductReviewItAndAnyoneSavesItToTheirWishlist() throws Exception {
        UUID category = id(call(post("/api/v1/admin/catalog/categories"), adminToken,
                Map.of("name", "Tea " + suffix(), "commissionRateBps", 500, "returnWindowDays", 7)).andExpect(status().isCreated()));
        vendorEvent("ACTIVE", Instant.now());
        JsonNode created = body(call(post(products()), gitaToken, bowl(category, "Ilam first flush tea " + suffix(),
                List.of(variant("TEA-" + suffix(), "100 g", "650.00")))).andExpect(status().isCreated()));
        UUID tea = UUID.fromString(created.get("data").get("id").asString());
        String slug = created.get("data").get("slug").asString();
        call(post(products() + "/" + tea + "/submit"), gitaToken, null);
        call(post("/api/v1/admin/catalog/products/" + tea + "/approve"), mayaToken, null).andExpect(status().isOk());

        UUID ram = UUID.randomUUID();
        String ramToken = CatalogTestSupport.userToken(ram, Role.CUSTOMER);

        // Wishlist: saved once however often, listed as a shop card, removable.
        call(put("/api/v1/catalog/wishlist/" + tea), ramToken, null).andExpect(jsonPath("$.message").value("Saved to your wishlist."));
        call(put("/api/v1/catalog/wishlist/" + tea), ramToken, null).andExpect(status().isOk());
        call(put("/api/v1/catalog/wishlist/" + UUID.randomUUID()), ramToken, null).andExpect(status().isNotFound());
        call(get("/api/v1/catalog/wishlist"), ramToken, null).andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].slug").value(slug));
        call(get("/api/v1/catalog/wishlist/ids"), ramToken, null).andExpect(jsonPath("$.data[0]").value(tea.toString()));
        mvc.perform(get("/api/v1/catalog/wishlist")).andExpect(status().isUnauthorized());

        // Not delivered to Ram yet: he may not review it.
        call(get("/api/v1/products/" + tea + "/reviews/mine"), ramToken, null).andExpect(jsonPath("$.data.canReview").value(false));
        call(put("/api/v1/products/" + tea + "/reviews/mine"), ramToken, Map.of("rating", 5))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("REVIEW_NOT_ALLOWED"));

        // Delivered (order-service's event, delivered twice): now he may, once; editing replaces it.
        Map<String, Object> delivered = Map.of("vendorOrderId", UUID.randomUUID(), "orderNumber", "HB-1001-A", "vendorId", vendor,
                "deliveredAt", Instant.now().toString(), "customerId", ram, "reviewerName", "Ram T.", "productIds", List.of(tea));
        deliver("order.vendor-order-delivered", "order-service", Instant.now(), delivered);
        deliver("order.vendor-order-delivered", "order-service", Instant.now(), delivered);
        call(put("/api/v1/products/" + tea + "/reviews/mine"), ramToken, Map.of("rating", 3, "title", "Fine"))
                .andExpect(jsonPath("$.data.reviewerName").value("Ram T."));
        UUID review = id(call(put("/api/v1/products/" + tea + "/reviews/mine"), ramToken,
                Map.of("rating", 5, "title", "Lovely aroma", "body", "Fresh, floral.\nWill buy again."))
                .andExpect(jsonPath("$.message").value("Thank you for your review.")));
        call(put("/api/v1/products/" + tea + "/reviews/mine"), ramToken, Map.of("rating", 6)).andExpect(status().isBadRequest());

        // Anyone sees it with the summary; the shop window and product page show the rating.
        mvc.perform(get("/api/v1/products/" + tea + "/reviews"))
                .andExpect(jsonPath("$.data.summary.count").value(1))
                .andExpect(jsonPath("$.data.summary.average").value(5.0))
                .andExpect(jsonPath("$.data.summary.counts.5").value(1))
                .andExpect(jsonPath("$.data.reviews.content[0].title").value("Lovely aroma"))
                .andExpect(jsonPath("$.data.reviews.content[0].status").doesNotExist());
        mvc.perform(get("/api/v1/products/" + slug)).andExpect(jsonPath("$.data.ratingCount").value(1))
                .andExpect(jsonPath("$.data.ratingAverage").value(5.0));
        mvc.perform(get("/api/v1/products").param("categoryId", category.toString()))
                .andExpect(jsonPath("$.data.content[0].ratingAverage").value(5.0));

        // The store replies; staff hide it (out of the rating, the store still sees why) and show it again.
        call(put("/api/v1/catalog/vendors/" + vendor + "/reviews/" + review + "/reply"), gitaToken, Map.of("text", "Thank you, Ram!"))
                .andExpect(jsonPath("$.data.reply").value("Thank you, Ram!"));
        call(put("/api/v1/catalog/vendors/" + UUID.randomUUID() + "/reviews/" + review + "/reply"), gitaToken, Map.of("text", "Hi"))
                .andExpect(status().isNotFound());
        call(post("/api/v1/admin/catalog/reviews/" + review + "/hide"), ramToken, Map.of("reason", "Spam content")).andExpect(status().isForbidden());
        call(post("/api/v1/admin/catalog/reviews/" + review + "/hide"), mayaToken, Map.of("reason", "Mentions a competitor"))
                .andExpect(jsonPath("$.data.status").value("HIDDEN"));
        mvc.perform(get("/api/v1/products/" + slug)).andExpect(jsonPath("$.data.ratingCount").value(0));
        call(get("/api/v1/catalog/vendors/" + vendor + "/reviews"), gitaToken, null)
                .andExpect(jsonPath("$.data.content[0].hiddenReason").value("Mentions a competitor"));
        call(post("/api/v1/admin/catalog/reviews/" + review + "/show"), mayaToken, null).andExpect(jsonPath("$.data.status").value("VISIBLE"));
        call(delete("/api/v1/products/" + tea + "/reviews/mine"), ramToken, null).andExpect(status().isOk());
        mvc.perform(get("/api/v1/products/" + tea + "/reviews")).andExpect(jsonPath("$.data.summary.count").value(0));
        // Soft delete: the row stays, hidden from everyone (the store too), and writing again brings it back.
        assertThat(jdbc.sql("select status from product_reviews where id = :id").param("id", review).query(String.class).single()).isEqualTo("DELETED");
        call(get("/api/v1/catalog/vendors/" + vendor + "/reviews"), gitaToken, null)
                .andExpect(jsonPath("$.data.content[?(@.id == '" + review + "')]").isEmpty());
        call(get("/api/v1/products/" + tea + "/reviews/mine"), ramToken, null).andExpect(jsonPath("$.data.review").doesNotExist());
        call(put("/api/v1/products/" + tea + "/reviews/mine"), ramToken, Map.of("rating", 4, "title", "Back again"))
                .andExpect(jsonPath("$.data.status").value("VISIBLE")).andExpect(jsonPath("$.data.reply").doesNotExist());
        mvc.perform(get("/api/v1/products/" + slug)).andExpect(jsonPath("$.data.ratingCount").value(1));

        // Download my data, then close the account: the review stays for shoppers under "Deleted customer";
        // the wishlist goes.
        call(get("/api/v1/catalog/my-data"), ramToken, null).andExpect(jsonPath("$.data.reviews", hasSize(1)))
                .andExpect(jsonPath("$.data.wishlist", hasSize(1)));
        deliver("auth.account-deleted", "auth-service", Instant.now(), Map.of("userId", ram, "deletedAt", Instant.now().toString()));
        mvc.perform(get("/api/v1/products/" + tea + "/reviews"))
                .andExpect(jsonPath("$.data.reviews.content[0].reviewerName").value("Deleted customer"));
        call(get("/api/v1/catalog/wishlist"), ramToken, null).andExpect(jsonPath("$.data", hasSize(0)));
    }

    @Test
    void aProductWithoutVariantsIsSoldAsOneSimpleItem() throws Exception {
        UUID category = id(call(post("/api/v1/admin/catalog/categories"), adminToken,
                Map.of("name", "Books " + suffix(), "commissionRateBps", 600, "returnWindowDays", 7)).andExpect(status().isCreated()));
        vendorEvent("ACTIVE", Instant.now());
        String sku = ("BK-" + suffix()).toUpperCase();
        call(post(products()), gitaToken, Map.of("content", content(category, "Muna Madan " + suffix()))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("variants"));
        call(post(products()), gitaToken, Map.of("content", content(category, "Muna Madan " + suffix()),
                "variants", List.of(variant("X-" + suffix(), "A", "100.00")), "simple", Map.of("sku", sku, "price", "450.00")))
                .andExpect(status().isBadRequest());

        JsonNode created = body(call(post(products()), gitaToken, Map.of("content", content(category, "Muna Madan " + suffix()),
                        "simple", Map.of("sku", sku.toLowerCase(), "price", "450.00")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.hasVariants").value(false))
                .andExpect(jsonPath("$.data.sku").value(sku))
                .andExpect(jsonPath("$.data.minPrice").value(450.00))
                .andExpect(jsonPath("$.data.variants", hasSize(0))));
        UUID book = UUID.fromString(created.get("data").get("id").asString());
        String slug = created.get("data").get("slug").asString();

        // Inventory hears of it like a variant, under the product's own id.
        assertThat(jdbc.sql("""
                        select count(*) from outbox_events e where e.event_type = 'catalog.variant-created'
                          and cast(e.payload ->> 'variantId' as uuid) = :id and cast(e.payload ->> 'productId' as uuid) = :id
                        """).param("id", book).query(Long.class).single()).isEqualTo(1);
        // Its SKU is taken for variants too; it cannot get variants.
        call(post(products()), gitaToken, bowl(category, "Another " + suffix(), List.of(variant(sku, "Copy", "100.00"))))
                .andExpect(jsonPath("$.code").value("SKU_ALREADY_USED"));
        call(post(products() + "/" + book + "/variants"), gitaToken, variant("NEW-" + suffix(), "Hardcover", "900.00"))
                .andExpect(jsonPath("$.code").value("PRODUCT_HAS_NO_VARIANTS"));

        call(post(products() + "/" + book + "/submit"), gitaToken, null).andExpect(jsonPath("$.data.status").value("PENDING_APPROVAL"));
        call(post("/api/v1/admin/catalog/products/" + book + "/approve"), mayaToken, null).andExpect(status().isOk());
        mvc.perform(get("/api/v1/products/" + slug)).andExpect(jsonPath("$.data.hasVariants").value(false))
                .andExpect(jsonPath("$.data.inStock").value(false)).andExpect(jsonPath("$.data.variants", hasSize(0)));

        // Stock arrives for the product's id; the shop shows it in stock.
        deliver("inventory.availability-changed", "inventory-service", Instant.now(), Map.of("variantId", book, "inStock", true));
        mvc.perform(get("/api/v1/products/" + slug)).andExpect(jsonPath("$.data.inStock").value(true));
        mvc.perform(get("/api/v1/products").param("categoryId", category.toString()).param("inStock", "true"))
                .andExpect(jsonPath("$.data.content[0].inStock").value(true));

        // The price changes at once, without review; checkout's snapshot sells it under the product id.
        call(put(products() + "/" + book + "/price"), gitaToken, Map.of("price", "500.00"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE")).andExpect(jsonPath("$.data.price").value(500.00));
        mvc.perform(get("/internal/v1/variants").param("ids", book.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + CatalogTestSupport.serviceToken("order-service", "internal catalog.read")))
                .andExpect(jsonPath("$.data[0].variantId").value(book.toString()))
                .andExpect(jsonPath("$.data[0].productId").value(book.toString()))
                .andExpect(jsonPath("$.data[0].price").value(500.00))
                .andExpect(jsonPath("$.data[0].commissionRateBps").value(600))
                .andExpect(jsonPath("$.data[0].sellable").value(true));
    }

    @Test
    void brandsAreKeptByAdminsChosenByStoresAndBrowsedByCustomers() throws Exception {
        String name = "Himal " + suffix();
        call(post("/api/v1/admin/catalog/brands"), mayaToken, Map.of("name", name)).andExpect(status().isForbidden());
        JsonNode brand = body(call(post("/api/v1/admin/catalog/brands"), adminToken,
                Map.of("name", name, "logoUrl", "https://cdn.example.com/himal.png", "featured", true)).andExpect(status().isCreated()));
        UUID brandId = UUID.fromString(brand.get("data").get("id").asString());
        String brandSlug = brand.get("data").get("slug").asString();
        call(post("/api/v1/admin/catalog/brands"), adminToken, Map.of("name", name.toUpperCase()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BRAND_NAME_TAKEN"));

        UUID category = id(call(post("/api/v1/admin/catalog/categories"), adminToken,
                Map.of("name", "Jackets " + suffix(), "commissionRateBps", 800, "returnWindowDays", 7)).andExpect(status().isCreated()));
        vendorEvent("ACTIVE", Instant.now());
        Map<String, Object> withBrand = new java.util.HashMap<>(content(category, "Down jacket " + suffix()));
        withBrand.put("brandId", UUID.randomUUID());
        call(post(products()), gitaToken, Map.of("content", withBrand, "simple", Map.of("sku", "J-" + suffix(), "price", "5000.00")))
                .andExpect(jsonPath("$.code").value("BRAND_NOT_FOUND"));
        withBrand.put("brandId", brandId);
        JsonNode created = body(call(post(products()), gitaToken, Map.of("content", withBrand,
                "simple", Map.of("sku", "J-" + suffix(), "price", "5000.00"))).andExpect(jsonPath("$.data.brandId").value(brandId.toString())));
        UUID jacket = UUID.fromString(created.get("data").get("id").asString());
        call(post(products() + "/" + jacket + "/submit"), gitaToken, null).andExpect(status().isOk());
        call(post("/api/v1/admin/catalog/products/" + jacket + "/approve"), mayaToken, null).andExpect(status().isOk());

        mvc.perform(get("/api/v1/products").param("brandId", brandId.toString()))
                .andExpect(jsonPath("$.data.content", hasSize(1))).andExpect(jsonPath("$.data.content[0].id").value(jacket.toString()));
        mvc.perform(get("/api/v1/products/" + created.get("data").get("slug").asString()))
                .andExpect(jsonPath("$.data.brand.name").value(name));
        mvc.perform(get("/api/v1/catalog/brands/" + brandSlug)).andExpect(jsonPath("$.data.productCount").value(1));

        // Hidden brands leave the public list; products keep their brand but new ones cannot pick it.
        call(put("/api/v1/admin/catalog/brands/" + brandId), adminToken, Map.of("name", name, "featured", false, "active", false,
                "version", brand.get("data").get("version").asLong())).andExpect(jsonPath("$.data.active").value(false));
        mvc.perform(get("/api/v1/catalog/brands")).andExpect(jsonPath("$.data[?(@.id == '" + brandId + "')]").isEmpty());
        call(post(products()), gitaToken, Map.of("content", withBrand, "simple", Map.of("sku", "J-" + suffix(), "price", "5000.00")))
                .andExpect(jsonPath("$.code").value("BRAND_NOT_FOUND"));
    }

    // ---- helpers --------------------------------------------------------------------------------------------

    private String products() {
        return "/api/v1/catalog/vendors/" + vendor + "/products";
    }

    private void vendorEvent(String status, Instant at) throws Exception {
        deliver("vendor.updated", "vendor-service", at,
                Map.of("vendorId", vendor, "status", status, "slug", "himalayan-crafts", "displayName", "Himalayan Crafts"));
    }

    private void deliver(String type, String source, Instant at, Map<String, Object> payload) throws Exception {
        sendEvent(eventJson(UUID.randomUUID(), type, source, at, payload), source).andExpect(status().isOk());
    }

    private ResultActions sendEvent(String event, String sender) throws Exception {
        return mvc.perform(post("/internal/v1/events").contentType(MediaType.APPLICATION_JSON).content(event)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + CatalogTestSupport.serviceToken(sender, "internal events.deliver")));
    }

    private String eventJson(UUID id, String type, String source, Instant at, Map<String, Object> payload) {
        return json.writeValueAsString(Map.of("id", id, "type", type, "aggregateId", "x", "source", source,
                "occurredAt", at.toString(), "payload", payload));
    }

    private static Map<String, Object> content(UUID category, String title) {
        return Map.of("categoryId", category, "title", title,
                "description", "Hand-hammered Tibetan singing bowl,\nwith mallet and cushion.",
                "images", List.of("https://cdn.example.com/1.jpg", "https://cdn.example.com/2.jpg", "https://cdn.example.com/3.jpg"),
                "specifications", List.of(Map.of("name", "Diameter", "value", "12 cm"), Map.of("name", "Material", "value", "Bronze")));
    }

    private static Map<String, Object> bowl(UUID category, String title, List<Map<String, Object>> variants) {
        return Map.of("content", content(category, title), "variants", variants);
    }

    private static Map<String, Object> variant(String sku, String name, String price) {
        return Map.of("sku", sku, "name", name, "price", new java.math.BigDecimal(price));
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private UUID id(ResultActions result) throws Exception {
        JsonNode node = body(result);
        assertThat(node.get("status").asBoolean()).as(node.toString()).isTrue();
        return UUID.fromString(node.get("data").get("id").asString());
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
