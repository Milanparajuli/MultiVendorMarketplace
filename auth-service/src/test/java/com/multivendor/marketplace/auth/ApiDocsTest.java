package com.multivendor.marketplace.auth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The published API description matches the code: groups, envelope, error codes, security. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AuthTestSupport.class)
class ApiDocsTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;

    @Test
    void publicDocumentDescribesTheEnvelopeAndErrors() throws Exception {
        JsonNode doc = json.readTree(mvc.perform(get("/v3/api-docs/public")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        List<String> paths = new ArrayList<>(doc.get("paths").propertyNames());
        assertThat(paths).isNotEmpty().allMatch(p -> p.startsWith("/api/"));
        assertThat(doc.at("/components/schemas/ApiErrorResponse/properties").propertyNames())
                .containsExactlyInAnyOrder("status", "code", "message", "data", "errors", "timestamp", "traceId");
        assertThat(doc.at("/components/securitySchemes/bearerAuth/scheme").asString()).isEqualTo("bearer");
        assertThat(doc.toString()).contains("INVALID_CREDENTIALS").contains("Unable to proceed. Please try again or contact IT support at");
        // Every operation documents the unexpected-failure response with the shared error schema.
        doc.get("paths").forEach(item -> item.forEach(op ->
                assertThat(op.at("/responses/500/content/application~1json/schema/$ref").asString())
                        .isEqualTo("#/components/schemas/ApiErrorResponse")));
        // Public endpoints need no token.
        assertThat(doc.at("/paths/~1api~1v1~1auth~1login/post").has("security")).isTrue();
        assertThat(doc.at("/paths/~1api~1v1~1auth~1login/post/security").isEmpty()).isTrue();
    }

    @Test
    void internalDocumentHoldsOnlyServiceEndpoints() throws Exception {
        JsonNode doc = json.readTree(mvc.perform(get("/v3/api-docs/internal")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(doc.get("paths").propertyNames()).isNotEmpty().allMatch(p -> p.startsWith("/internal/")).contains("/internal/v1/users/{id}");
    }
}
