package com.multivendor.marketplace.catalog;

import com.multivendor.marketplace.catalog.discovery.RecommendationModel;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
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
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Bulk import, questions, back-in-stock alerts, recommendations, sponsored products and the customer's reviews. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(CatalogTestSupport.class)
class GrowthFeaturesIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    RecommendationModel model;
    @MockitoBean
    VendorAccess access;
    @Autowired
    com.multivendor.marketplace.shared.test.TestTenant testTenant;

    final UUID vendor = UUID.randomUUID();
    String adminToken;
    String mayaToken;
    String gitaToken;

    @org.junit.jupiter.api.AfterEach
    void allFeaturesBack() {
        testTenant.reset();
    }

    @Test
    void aFeatureLeftOutOfThePlanIsRefusedAndItsJobDoesNothing() throws Exception {
        testTenant.without(com.multivendor.marketplace.shared.kernel.tenant.Feature.PRODUCT_QUESTIONS,
                com.multivendor.marketplace.shared.kernel.tenant.Feature.RECOMMENDATIONS,
                com.multivendor.marketplace.shared.kernel.tenant.Feature.PRODUCT_IMPORT);
        UUID any = UUID.randomUUID();
        mvc.perform(get("/api/v1/products/" + any + "/questions"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FEATURE_NOT_IN_PLAN"));
        mvc.perform(get("/api/v1/products/" + any + "/similar")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/catalog/vendors/" + vendor + "/imports").header("Authorization", "Bearer " + gitaToken))
                .andExpect(status().isForbidden());
        // What is not switched off still works: recently viewed belongs to browsing, not to recommendations.
        mvc.perform(post("/api/v1/products/" + any + "/views").header("X-Visitor-Id", "visitor-12345")).andExpect(status().isOk());
        org.assertj.core.api.Assertions.assertThat(model.run(null).processed()).isZero();
    }

    @BeforeEach
    void setUp() throws Exception {
        adminToken = CatalogTestSupport.userToken(UUID.randomUUID(), Role.ADMIN);
        mayaToken = CatalogTestSupport.userToken(UUID.randomUUID(), Role.MODERATOR);
        gitaToken = CatalogTestSupport.userToken(UUID.randomUUID(), Role.VENDOR_OWNER);
        given(access.require(any(), any())).willAnswer(inv -> CurrentUser.require().id());
        given(access.requireActive(any(), any())).willAnswer(inv -> CurrentUser.require().id());
        deliver("vendor.updated", "vendor-service", Instant.now(),
                Map.of("vendorId", vendor, "status", "ACTIVE", "slug", "kathmandu-living-" + suffix(), "displayName", "Kathmandu Living"));
    }

    @Test
    void csvImportReportsEveryProblemThenCreatesProductsVariantsAndOpeningStock() throws Exception {
        String root = "Home " + suffix();
        UUID home = category(root, null);
        String kitchen = "Kitchen " + suffix();
        category(kitchen, home);
        String tag = suffix().toUpperCase();
        String bad = """
                handle,title,description,category,brand,images,specifications,sku,variant,price,stock
                jug,Copper jug,,%s > Nowhere,,http://insecure/x.jpg,Capacity 1.5 L,JUG-%s,,abc,MAIN:x
                mug,Mug,,%s > %s,No Such Brand,,,MUG-%s,Red,250,
                mug,,,,,,,MUG-%s,Red,250,
                """.formatted(root, tag, root, kitchen, tag, tag);
        call(post(imports()), gitaToken, Map.of("fileName", "bad.csv", "content", bad, "dryRun", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.importId").doesNotExist())
                .andExpect(jsonPath("$.data.problems[?(@.column == 'category' && @.line == 2)]").isNotEmpty())
                .andExpect(jsonPath("$.data.problems[?(@.column == 'images')]").isNotEmpty())
                .andExpect(jsonPath("$.data.problems[?(@.column == 'specifications')]").isNotEmpty())
                .andExpect(jsonPath("$.data.problems[?(@.column == 'price')]").isNotEmpty())
                .andExpect(jsonPath("$.data.problems[?(@.column == 'stock')]").isNotEmpty())
                .andExpect(jsonPath("$.data.problems[?(@.column == 'brand')]").isNotEmpty())
                .andExpect(jsonPath("$.data.problems[?(@.column == 'sku' && @.line == 4)]").isNotEmpty())
                .andExpect(jsonPath("$.data.problems[?(@.column == 'variant' && @.line == 4)]").isNotEmpty());
        // A real run of a bad file writes nothing either.
        call(post(imports()), gitaToken, Map.of("fileName", "bad.csv", "content", bad))
                .andExpect(jsonPath("$.data.importId").doesNotExist());
        assertThat(jdbc.sql("select count(*) from products where vendor_id = :v").param("v", vendor).query(Long.class).single()).isZero();

        String good = """
                handle,title,description,category,brand,images,specifications,sku,variant,price,stock
                topi,Dhaka topi,"Hand-woven, from Palpa",%s,,https://cdn.example.com/t.jpg,"Material: cotton | Origin: Palpa",TOPI-S-%s,Small,850,MAIN:10|DEPOT:5
                topi,,,,,,,TOPI-L-%s,Large,"1,200.50",7
                jug,Copper jug,,%s > %s,,https://cdn.example.com/j.jpg,Capacity: 1.5 L,JUG-%s,,2400,
                """.formatted(kitchen, tag, tag, root, kitchen, tag);
        call(post(imports()), gitaToken, Map.of("fileName", "good.csv", "content", good, "dryRun", true))
                .andExpect(jsonPath("$.data.problems", hasSize(0)))
                .andExpect(jsonPath("$.data.products").value(2))
                .andExpect(jsonPath("$.data.variants").value(3))
                .andExpect(jsonPath("$.data.stockLines").value(3))
                .andExpect(jsonPath("$.message").value("The file is ready to import."));
        JsonNode result = body(call(post(imports()), gitaToken, Map.of("fileName", "good.csv", "content", good))
                .andExpect(jsonPath("$.data.created", hasSize(2)))
                .andExpect(jsonPath("$.data.created[0].status").value("DRAFT"))
                .andExpect(jsonPath("$.data.created[0].variants").value(2)));
        UUID importId = UUID.fromString(result.get("data").get("importId").asString());

        assertThat(jdbc.sql("select has_variants from products where vendor_id = :v and title = 'Copper jug'").param("v", vendor)
                .query(Boolean.class).single()).isFalse();
        assertThat(jdbc.sql("select price from product_variants where sku = :s").param("s", "TOPI-L-" + tag)
                .query(java.math.BigDecimal.class).single()).isEqualByComparingTo("1200.50");
        JsonNode stock = json.readTree(jdbc.sql("""
                        select e.payload::text from outbox_events e where e.event_type = 'catalog.stock-imported'
                        and e.payload ->> 'importId' = :id""").param("id", importId.toString()).query(String.class).single());
        assertThat(stock.get("lines")).hasSize(3);
        assertThat(stock.get("lines").get(1).get("warehouseCode").asString()).isEqualTo("DEPOT");
        assertThat(stock.get("lines").get(2).get("quantity").asInt()).isEqualTo(7);
        call(get(imports()), gitaToken, null).andExpect(jsonPath("$.data[0].created").value(2));
        // The same file again: every SKU is now taken.
        call(post(imports()), gitaToken, Map.of("fileName", "good.csv", "content", good))
                .andExpect(jsonPath("$.data.problems", hasSize(3)));
        call(get(imports() + "/template"), gitaToken, null).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.startsWith("handle,title,description")));
    }

    @Test
    void customersAskTheStoreAnswersStaffModerate() throws Exception {
        UUID category = category("Bags " + suffix(), null);
        Live bag = live(category, "Dhaka bag " + suffix(), true);
        UUID sita = UUID.randomUUID();
        String sitaToken = CatalogTestSupport.userToken(sita, Role.CUSTOMER);

        mvc.perform(post("/api/v1/products/" + bag.id + "/questions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"Is it waterproof?\",\"name\":\"Sita\"}")).andExpect(status().isUnauthorized());
        UUID question = id(call(post("/api/v1/products/" + bag.id + "/questions"), sitaToken,
                Map.of("question", "Is the lining waterproof?", "name", "Sita S."))
                .andExpect(jsonPath("$.data.customerId").value(sita.toString())));
        assertThat(outbox("catalog.question-asked", question)).isEqualTo(1);
        call(get("/api/v1/catalog/vendors/" + vendor + "/questions"), gitaToken, null)
                .andExpect(jsonPath("$.data.content", hasSize(1)))
                .andExpect(jsonPath("$.data.content[0].customerId").doesNotExist());

        call(put("/api/v1/catalog/vendors/" + vendor + "/questions/" + question + "/answer"), gitaToken,
                Map.of("answer", "Yes, the inner lining is waxed cotton.")).andExpect(jsonPath("$.data.answer").exists());
        call(put("/api/v1/catalog/vendors/" + vendor + "/questions/" + question + "/answer"), gitaToken,
                Map.of("answer", "Yes, the inner lining is waxed cotton canvas.")).andExpect(status().isOk());
        assertThat(outbox("catalog.question-answered", question)).as("told once").isEqualTo(1);
        call(put("/api/v1/catalog/vendors/" + UUID.randomUUID() + "/questions/" + question + "/answer"), gitaToken,
                Map.of("answer", "Not my product")).andExpect(jsonPath("$.code").value("QUESTION_NOT_FOUND"));

        mvc.perform(get("/api/v1/products/" + bag.id + "/questions"))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.questions[0].answer").value("Yes, the inner lining is waxed cotton canvas."))
                .andExpect(jsonPath("$.data.questions[0].customerId").doesNotExist());
        call(delete("/api/v1/products/" + bag.id + "/questions/" + question), sitaToken, null)
                .andExpect(jsonPath("$.code").value("QUESTION_NOT_FOUND"));   // answered: no longer withdrawable

        call(put("/api/v1/admin/catalog/questions/" + question + "/hidden"), mayaToken, Map.of("reason", "Off topic"))
                .andExpect(jsonPath("$.data.hidden").value(true));
        mvc.perform(get("/api/v1/products/" + bag.id + "/questions")).andExpect(jsonPath("$.data.total").value(0));
        call(get("/api/v1/admin/catalog/questions?hidden=true"), mayaToken, null).andExpect(status().isOk());
        call(put("/api/v1/admin/catalog/questions/" + question + "/hidden"), sitaToken, Map.of("reason", "x"))
                .andExpect(status().isForbidden());
    }

    @Test
    void customersWaitingForASoldOutItemAreToldOnceItIsBack() throws Exception {
        UUID category = category("Shoes " + suffix(), null);
        Live shoe = live(category, "Goldstar shoe " + suffix(), false);
        UUID hari = UUID.randomUUID();
        String hariToken = CatalogTestSupport.userToken(hari, Role.CUSTOMER);
        String alert = "/api/v1/products/" + shoe.id + "/stock-alerts/" + shoe.variant;

        call(put(alert), hariToken, null).andExpect(jsonPath("$.message").value("We will let you know when it is back."));
        call(put(alert), hariToken, null).andExpect(status().isOk());
        call(get("/api/v1/products/" + shoe.id + "/stock-alerts"), hariToken, null).andExpect(jsonPath("$.data[0]").value(shoe.variant.toString()));
        call(put("/api/v1/products/" + shoe.id + "/stock-alerts/" + UUID.randomUUID()), hariToken, null)
                .andExpect(jsonPath("$.code").value("VARIANT_NOT_FOUND"));

        deliver("inventory.availability-changed", "inventory-service", Instant.now(), Map.of("variantId", shoe.variant, "inStock", true));
        deliver("inventory.availability-changed", "inventory-service", Instant.now().plusSeconds(1), Map.of("variantId", shoe.variant, "inStock", true));
        List<String> payloads = jdbc.sql("select payload::text from outbox_events where event_type = 'catalog.back-in-stock' and payload ->> 'variantId' = :v")
                .param("v", shoe.variant.toString()).query(String.class).list();
        assertThat(payloads).hasSize(1);
        assertThat(json.readTree(payloads.getFirst()).get("customerIds").get(0).asString()).isEqualTo(hari.toString());
        call(get("/api/v1/products/" + shoe.id + "/stock-alerts"), hariToken, null).andExpect(jsonPath("$.data", hasSize(0)));
        call(put(alert), hariToken, null).andExpect(jsonPath("$.code").value("ALREADY_IN_STOCK"));
    }

    @Test
    void recommendationsLearnFromPurchasesAndViews() throws Exception {
        UUID category = category("Tea " + suffix(), null);
        Live tea = live(category, "Ilam tea " + suffix(), true);
        Live kettle = live(category("Kettles " + suffix(), null), "Copper kettle " + suffix(), true);
        Live cups = live(category, "Clay cups " + suffix(), true);
        Live other = live(category, "Coffee " + suffix(), true);

        // Three customers buy tea with the kettle; one buys tea with cups.
        for (int i = 0; i < 3; i++) {
            delivered(UUID.randomUUID(), List.of(tea.id, kettle.id));
        }
        UUID ram = UUID.randomUUID();
        delivered(ram, List.of(tea.id, cups.id));
        // A guest looks at tea, then coffee.
        String guest = "guest-" + suffix();
        view(tea.id, null, guest);
        view(other.id, null, guest);
        view(other.id, null, guest);
        mvc.perform(post("/api/v1/products/" + UUID.randomUUID() + "/views").header("X-Visitor-Id", guest)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/products/" + tea.id + "/views").header("X-Visitor-Id", "<bad>")).andExpect(status().isBadRequest());

        assertThat(model.rebuild()).isPositive();

        mvc.perform(get("/api/v1/products/" + tea.id + "/bought-together"))
                .andExpect(jsonPath("$.data[0].product.id").value(kettle.id.toString()))
                .andExpect(jsonPath("$.data[0].reason").value("BOUGHT_TOGETHER"))
                .andExpect(jsonPath("$.data[1].product.id").value(cups.id.toString()));
        mvc.perform(get("/api/v1/products/" + tea.id + "/similar"))
                .andExpect(jsonPath("$.data[?(@.product.id == '" + tea.id + "')]").isEmpty())
                .andExpect(jsonPath("$.data[?(@.product.id == '" + other.id + "')]").isNotEmpty());
        mvc.perform(get("/api/v1/catalog/recommendations/trending").param("categoryId", category.toString()))
                .andExpect(jsonPath("$.data[0].product.id").value(tea.id.toString()));

        // Ram bought tea and cups: for him, the kettle (bought with tea by others), never what he already has.
        String ramToken = CatalogTestSupport.userToken(ram, Role.CUSTOMER);
        view(kettle.id, ramToken, null);
        call(get("/api/v1/catalog/recommendations/for-you"), ramToken, null)
                .andExpect(jsonPath("$.data[?(@.product.id == '" + tea.id + "')]").isEmpty())
                .andExpect(jsonPath("$.data[?(@.product.id == '" + cups.id + "')]").isEmpty());
        call(get("/api/v1/catalog/recently-viewed"), ramToken, null).andExpect(jsonPath("$.data[0].id").value(kettle.id.toString()));
        call(delete("/api/v1/catalog/recently-viewed"), ramToken, null).andExpect(status().isOk());
        call(get("/api/v1/catalog/recently-viewed"), ramToken, null).andExpect(jsonPath("$.data", hasSize(0)));

        // A first-time guest: popular products; a guest with local history: related ones. Cards for local history.
        mvc.perform(get("/api/v1/catalog/recommendations/for-you")).andExpect(jsonPath("$.data[0].reason").value("POPULAR"));
        mvc.perform(get("/api/v1/catalog/recommendations/for-you").param("seen", kettle.id.toString()))
                .andExpect(jsonPath("$.data[0].reason").value("FOR_YOU"));
        mvc.perform(get("/api/v1/catalog/cards").param("ids", cups.id + "," + UUID.randomUUID() + "," + tea.id))
                .andExpect(jsonPath("$.data", hasSize(2))).andExpect(jsonPath("$.data[0].id").value(cups.id.toString()));
    }

    @Test
    void sponsoredProductsArePaidForShownInSlotsAndCounted() throws Exception {
        UUID category = category("Rugs " + suffix(), null);
        Live rug = live(category, "Tibetan rug " + suffix(), true);
        String vendorBase = "/api/v1/catalog/vendors/" + vendor + "/sponsorships";

        call(put("/api/v1/admin/catalog/sponsorships/settings"), adminToken,
                Map.of("enabled", true, "dailyRate", "200.00", "vatRateBps", 1300, "maxSlots", 4)).andExpect(status().isOk());
        call(put("/api/v1/admin/catalog/sponsorships/settings"), mayaToken,
                Map.of("enabled", true, "dailyRate", "1.00", "vatRateBps", 1300, "maxSlots", 4)).andExpect(status().isForbidden());
        UUID id = id(call(post(vendorBase), gitaToken, Map.of("productId", rug.id, "days", 7))
                .andExpect(jsonPath("$.data.status").value("REQUESTED"))
                .andExpect(jsonPath("$.data.fee").value(1400.00))
                .andExpect(jsonPath("$.data.vat").value(182.00)));
        call(post(vendorBase), gitaToken, Map.of("productId", rug.id, "days", 3)).andExpect(jsonPath("$.code").value("SPONSORSHIP_ALREADY_REQUESTED"));
        call(post(vendorBase), gitaToken, Map.of("productId", rug.id, "days", 31)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/catalog/sponsored").param("categoryId", category.toString())).andExpect(jsonPath("$.data", hasSize(0)));

        call(post("/api/v1/admin/catalog/sponsorships/" + id + "/approve"), mayaToken, null)
                .andExpect(jsonPath("$.data.status").value("LIVE"));
        call(post("/api/v1/admin/catalog/sponsorships/" + id + "/reject"), mayaToken, Map.of("reason", "late"))
                .andExpect(jsonPath("$.code").value("SPONSORSHIP_NOT_PENDING"));
        JsonNode approved = json.readTree(jdbc.sql("select payload::text from outbox_events where event_type = 'catalog.sponsorship-approved' and payload ->> 'sponsorshipId' = :id")
                .param("id", id.toString()).query(String.class).single());
        assertThat(approved.get("fee").decimalValue()).isEqualByComparingTo("1400.00");
        assertThat(approved.get("days").asInt()).isEqualTo(7);

        mvc.perform(get("/api/v1/catalog/sponsored").param("categoryId", category.toString()))
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].sponsorshipId").value(id.toString()))
                .andExpect(jsonPath("$.data[0].product.id").value(rug.id.toString()));
        mvc.perform(post("/api/v1/catalog/sponsored/" + id + "/click")).andExpect(status().isOk());
        call(get(vendorBase + "?status=LIVE"), gitaToken, null)
                .andExpect(jsonPath("$.data.content[0].impressions").value(1))
                .andExpect(jsonPath("$.data.content[0].clicks").value(1));
        call(get(vendorBase + "/settings"), gitaToken, null).andExpect(jsonPath("$.data.dailyRate").value(200.00));
    }

    @Test
    void customersSeeTheirReviewsAndWhatTheyCanReviewOnlyAfterDelivery() throws Exception {
        UUID category = category("Books " + suffix(), null);
        Live book = live(category, "Muna Madan " + suffix(), true);
        Live notBought = live(category, "Shirish ko Phool " + suffix(), true);
        UUID gopal = UUID.randomUUID();
        String token = CatalogTestSupport.userToken(gopal, Role.CUSTOMER);

        call(get("/api/v1/catalog/me/reviews"), token, null)
                .andExpect(jsonPath("$.data.toReview", hasSize(0))).andExpect(jsonPath("$.data.written", hasSize(0)));
        call(put("/api/v1/products/" + notBought.id + "/reviews/mine"), token, Map.of("rating", 5))
                .andExpect(jsonPath("$.code").value("REVIEW_NOT_ALLOWED"));

        delivered(gopal, List.of(book.id));
        call(get("/api/v1/catalog/me/reviews"), token, null)
                .andExpect(jsonPath("$.data.toReview", hasSize(1)))
                .andExpect(jsonPath("$.data.toReview[0].productId").value(book.id.toString()));
        call(put("/api/v1/products/" + book.id + "/reviews/mine"), token, Map.of("rating", 4, "title", "A classic")).andExpect(status().isOk());
        call(get("/api/v1/catalog/me/reviews"), token, null)
                .andExpect(jsonPath("$.data.toReview", hasSize(0)))
                .andExpect(jsonPath("$.data.written[0].rating").value(4));
        mvc.perform(get("/api/v1/catalog/me/reviews")).andExpect(status().isUnauthorized());
    }

    // ---- helpers --------------------------------------------------------------------------------------------

    record Live(UUID id, UUID variant) {
    }

    /** An approved product with one variant, in stock or sold out. */
    private Live live(UUID category, String title, boolean inStock) throws Exception {
        JsonNode created = body(call(post(products()), gitaToken, Map.of("content", Map.of("categoryId", category, "title", title,
                        "description", "Made in Nepal.", "images", List.of("https://cdn.example.com/1.jpg", "https://cdn.example.com/2.jpg",
                                "https://cdn.example.com/3.jpg"), "specifications", List.of(Map.of("name", "Origin", "value", "Nepal"))),
                "variants", List.of(Map.of("sku", "G-" + suffix(), "name", "Standard", "price", new java.math.BigDecimal("1000.00")))))
                .andExpect(status().isCreated()));
        UUID id = UUID.fromString(created.get("data").get("id").asString());
        UUID variant = UUID.fromString(created.get("data").get("variants").get(0).get("id").asString());
        call(post(products() + "/" + id + "/submit"), gitaToken, null).andExpect(status().isOk());
        call(post("/api/v1/admin/catalog/products/" + id + "/approve"), mayaToken, null).andExpect(status().isOk());
        if (inStock) {
            deliver("inventory.availability-changed", "inventory-service", Instant.now(), Map.of("variantId", variant, "inStock", true));
        }
        return new Live(id, variant);
    }

    private void delivered(UUID customer, List<UUID> productIds) throws Exception {
        deliver("order.vendor-order-delivered", "order-service", Instant.now(), Map.of("vendorOrderId", UUID.randomUUID(),
                "orderNumber", "T-1", "vendorId", vendor, "deliveredAt", Instant.now().toString(), "customerId", customer,
                "reviewerName", "Test C.", "productIds", productIds));
    }

    private void view(UUID product, String token, String visitor) throws Exception {
        var request = post("/api/v1/products/" + product + "/views");
        if (visitor != null) {
            request.header("X-Visitor-Id", visitor);
        }
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        mvc.perform(request).andExpect(status().isOk());
    }

    private UUID category(String name, UUID parent) throws Exception {
        Map<String, Object> body = new java.util.HashMap<>(Map.of("name", name, "commissionRateBps", 500, "returnWindowDays", 7));
        if (parent != null) {
            body.put("parentId", parent);
        }
        return id(call(post("/api/v1/admin/catalog/categories"), adminToken, body).andExpect(status().isCreated()));
    }

    private long outbox(String type, UUID aggregate) {
        return jdbc.sql("select count(*) from outbox_events where event_type = :t and aggregate_id = :a")
                .param("t", type).param("a", aggregate.toString()).query(Long.class).single();
    }

    private String products() {
        return "/api/v1/catalog/vendors/" + vendor + "/products";
    }

    private String imports() {
        return "/api/v1/catalog/vendors/" + vendor + "/imports";
    }

    private void deliver(String type, String source, Instant at, Map<String, Object> payload) throws Exception {
        String event = json.writeValueAsString(Map.of("id", UUID.randomUUID(), "type", type, "aggregateId", "x", "source", source,
                "occurredAt", at.toString(), "payload", payload));
        mvc.perform(post("/internal/v1/events").contentType(MediaType.APPLICATION_JSON).content(event)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + CatalogTestSupport.serviceToken(source, "internal events.deliver")))
                .andExpect(status().isOk());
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
