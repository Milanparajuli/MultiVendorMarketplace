package com.multivendor.marketplace.transfer;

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
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TransferTestSupport.class)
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
        assertThat(doc.path("paths").propertyNames()).contains("/api/v1/transfers/vendors/{vendorId}/{transferId}/dispatch");
        assertThat(doc.toString()).contains("TRANSFER_NOT_FOUND").contains("VENDOR_NOT_FOUND");
        // Every operation documents the unexpected-failure response with the shared error schema.
        doc.path("paths").forEach(item -> item.forEach(op ->
                assertThat(op.at("/responses/500/content/application~1json/schema/$ref").asString())
                        .isEqualTo("#/components/schemas/ApiErrorResponse")));
    }

    @Test
    void internalDocumentHoldsOnlyServiceEndpoints() throws Exception {
        JsonNode doc = json.readTree(mvc.perform(get("/v3/api-docs/internal")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(doc.path("paths").propertyNames()).allMatch(p -> p.startsWith("/internal/"));
    }
}
