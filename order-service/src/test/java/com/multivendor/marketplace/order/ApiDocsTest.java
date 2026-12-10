package com.multivendor.marketplace.order;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The published API description matches the code: groups, envelope, error codes, security.
 * Once endpoints exist, also assert that the document is not empty and names one of this service's error codes.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(OrderTestSupport.class)
class ApiDocsTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;

    @Test
    void publicDocumentHoldsOnlyPublicEndpointsWithTheErrorEnvelope() throws Exception {
        JsonNode doc = json.readTree(mvc.perform(get("/v3/api-docs/public")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(doc.path("paths").propertyNames()).allMatch(p -> p.startsWith("/api/"));
        // Every operation documents the unexpected-failure response with the shared error schema.
        doc.path("paths").forEach(item -> item.forEach(op ->
                assertThat(op.at("/responses/500/content/application~1json/schema/$ref").asString())
                        .isEqualTo("#/components/schemas/ApiErrorResponse")));
        // Every operation takes the marketplace header; plan-gated ones name their feature and the codes.
        doc.path("paths").forEach(item -> item.forEach(op -> assertThat(op.path("parameters").findValuesAsString("name")).contains("X-Tenant")));
        JsonNode coupons = doc.at("/paths/~1api~1v1~1admin~1coupons/get");
        assertThat(coupons.path("x-plan-feature").asString()).isEqualTo("COUPONS");
        assertThat(coupons.path("description").asString()).contains("FEATURE_NOT_IN_PLAN");
        assertThat(coupons.at("/responses/403/description").asString()).contains("TENANT_MISMATCH", "FEATURE_NOT_IN_PLAN");
        assertThat(doc.at("/info/description").asString()).contains("X-Tenant", "QUOTA_EXCEEDED");
    }

    @Test
    void internalDocumentHoldsOnlyServiceEndpoints() throws Exception {
        JsonNode doc = json.readTree(mvc.perform(get("/v3/api-docs/internal")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(doc.path("paths").propertyNames()).allMatch(p -> p.startsWith("/internal/"));
    }
}
