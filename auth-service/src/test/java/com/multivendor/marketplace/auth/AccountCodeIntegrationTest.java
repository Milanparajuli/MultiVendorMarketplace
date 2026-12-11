package com.multivendor.marketplace.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.multivendor.marketplace.auth.client.CommunicationCodesClient;
import com.multivendor.marketplace.auth.client.CommunicationCodesClient.Issued;
import com.multivendor.marketplace.auth.client.CommunicationCodesClient.VerifyRequest;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.error.SimpleErrorCode;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Forgotten passwords and email verification; communication-service (which emails and checks codes) is mocked. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AuthTestSupport.class)
class AccountCodeIntegrationTest {

    static final String PASSWORD = "Sita-pass-2026";
    static final String GOOD_CODE = "123456";

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcClient jdbc;
    @MockitoBean
    CommunicationCodesClient codes;
    @MockitoBean
    com.multivendor.marketplace.auth.client.OrderStandingClient orders;

    @BeforeEach
    void communicationServiceAcceptsOnlyTheGoodCode() {
        when(codes.send(any())).thenReturn(ApiResponse.ok(new Issued(Instant.now().plusSeconds(600), Instant.now().plusSeconds(60)), "Code sent."));
        doAnswer(call -> {
            VerifyRequest request = call.getArgument(0);
            if (!GOOD_CODE.equals(request.code())) {
                throw remote("CODE_INVALID", HttpStatus.UNPROCESSABLE_CONTENT);
            }
            return ApiResponse.ok("Code accepted.");
        }).when(codes).verify(any());
    }

    @Test
    void aForgottenPasswordIsResetWithTheEmailedCodeAndEveryDeviceIsSignedOut() throws Exception {
        String email = uniqueEmail();
        JsonNode session = register(email);
        UUID userId = UUID.fromString(session.get("user").get("id").asString());

        // Same answer for an address nobody uses, and nothing is sent.
        String unknown = uniqueEmail();
        post("/api/v1/auth/password/forgot", Map.of("email", unknown), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("If an account uses this email, a code to reset the password was sent to it."));
        verify(codes, never()).send(argThat(r -> r.email().equals(unknown)));

        post("/api/v1/auth/password/forgot", Map.of("email", email.toUpperCase()), null).andExpect(status().isOk());
        verify(codes).send(argThat(r -> r.purpose().equals("PASSWORD_RESET") && r.userId().equals(userId) && r.email().equals(email)));

        // Asking again too soon looks the same from outside.
        when(codes.send(any())).thenThrow(remote("CODE_RECENTLY_SENT", HttpStatus.TOO_MANY_REQUESTS));
        post("/api/v1/auth/password/forgot", Map.of("email", email), null).andExpect(status().isOk());

        post("/api/v1/auth/password/reset", reset(email, "654321"), null)
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("CODE_INVALID"));
        post("/api/v1/auth/password/reset", reset(unknown, GOOD_CODE), null)
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("CODE_INVALID"));
        post("/api/v1/auth/password/reset", Map.of("email", email, "code", "12ab", "newPassword", "weak"), null)
                .andExpect(status().isBadRequest());

        post("/api/v1/auth/password/reset", reset(email, GOOD_CODE), null).andExpect(status().isOk());
        post("/api/v1/auth/refresh", Map.of("refreshToken", session.get("refreshToken").asString()), null).andExpect(status().isUnauthorized());
        post("/api/v1/auth/login", Map.of("email", email, "password", PASSWORD), null).andExpect(status().isUnauthorized());
        post("/api/v1/auth/login", Map.of("email", email, "password", "Fresh-pass-2027"), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.user.emailVerified").value(true));
        assertThat(jdbc.sql("select payload ->> 'how' from outbox_events where event_type = 'auth.password-changed' and aggregate_id = :id")
                .param("id", userId.toString()).query(String.class).list()).containsExactly("RESET");
    }

    @Test
    void aCustomerClosesTheirAccountOnceNothingIsUnderWayAndIsForgotten() throws Exception {
        String email = uniqueEmail();
        JsonNode session = register(email);
        String access = session.get("accessToken").asString();
        UUID userId = UUID.fromString(session.get("user").get("id").asString());
        mvc.perform(MockMvcRequestBuilders.get("/api/v1/users/me/export").header(HttpHeaders.AUTHORIZATION, "Bearer " + access))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.email").value(email)).andExpect(jsonPath("$.data.roles[0]").value("CUSTOMER"));

        post("/api/v1/users/me/deletion", Map.of("password", "Wrong-pass-2026"), access)
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_INCORRECT"));
        when(orders.standing(userId)).thenReturn(ApiResponse.ok(new com.multivendor.marketplace.auth.client.OrderStandingClient.Standing(1), "ok"));
        post("/api/v1/users/me/deletion", Map.of("password", PASSWORD), access)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_HAS_OPEN_ORDERS"));
        // Someone who works for a store must hand that over first.
        jdbc.sql("insert into user_roles (user_id, role) values (:id, 'VENDOR_OWNER')").param("id", userId).update();
        when(orders.standing(userId)).thenReturn(ApiResponse.ok(new com.multivendor.marketplace.auth.client.OrderStandingClient.Standing(0), "ok"));
        post("/api/v1/users/me/deletion", Map.of("password", PASSWORD), access)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_HAS_ROLES"));
        jdbc.sql("delete from user_roles where user_id = :id and role = 'VENDOR_OWNER'").param("id", userId).update();

        post("/api/v1/users/me/deletion", Map.of("password", PASSWORD), access).andExpect(status().isOk());
        var row = jdbc.sql("select email, full_name, phone, status from users where id = :id").param("id", userId).query().singleRow();
        assertThat(row.get("email")).isEqualTo("deleted-" + userId + "@deleted.invalid");
        assertThat(row.get("full_name")).isEqualTo("Deleted customer");
        assertThat(row.get("phone")).isNull();
        assertThat(row.get("status")).isEqualTo("DELETED");
        assertThat(jdbc.sql("select count(*) from user_roles where user_id = :id").param("id", userId).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from outbox_events where event_type = 'auth.account-deleted' and aggregate_id = :id")
                .param("id", userId.toString()).query(Long.class).single()).isEqualTo(1);
        // Every session ends, the old sign-in no longer works, and the address is free to register again.
        post("/api/v1/auth/refresh", Map.of("refreshToken", session.get("refreshToken").asString()), null).andExpect(status().isUnauthorized());
        post("/api/v1/auth/login", Map.of("email", email, "password", PASSWORD), null).andExpect(status().isUnauthorized());
        register(email);
    }

    @Test
    void theEmailAddressIsConfirmedWithTheCodeSentOnRegistration() throws Exception {
        String email = uniqueEmail();
        JsonNode session = register(email);
        String access = session.get("accessToken").asString();
        assertThat(session.get("user").get("emailVerified").asBoolean()).isFalse();
        verify(codes).send(argThat(r -> r.purpose().equals("EMAIL_VERIFICATION") && r.email().equals(email)));

        post("/api/v1/auth/email-verification/send", Map.of(), null).andExpect(status().isUnauthorized());
        post("/api/v1/auth/email-verification/send", Map.of(), access).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resendAfter").exists());
        post("/api/v1/auth/email-verification/confirm", Map.of("code", "000000"), access)
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("CODE_INVALID"));
        post("/api/v1/auth/email-verification/confirm", Map.of("code", GOOD_CODE), access)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.emailVerified").value(true));
        post("/api/v1/auth/email-verification/send", Map.of(), access)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMAIL_ALREADY_VERIFIED"));
    }

    @Test
    void registrationStillSucceedsWhenTheCodeCannotBeSent() throws Exception {
        when(codes.send(any())).thenThrow(remote("SERVICE_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE));
        JsonNode session = register(uniqueEmail());
        assertThat(session.get("user").get("emailVerified").asBoolean()).isFalse();
        post("/api/v1/users/me/password", Map.of("currentPassword", PASSWORD, "newPassword", "Brand-new-pass-9"),
                session.get("accessToken").asString()).andExpect(status().isOk());
        assertThat(jdbc.sql("select payload ->> 'how' from outbox_events where event_type = 'auth.password-changed' and aggregate_id = :id")
                .param("id", session.get("user").get("id").asString()).query(String.class).list()).containsExactly("CHANGED");
    }

    private static BusinessException remote(String code, HttpStatus status) {
        return new BusinessException(new SimpleErrorCode(code, status, code));
    }

    private static Map<String, String> reset(String email, String code) {
        return Map.of("email", email, "code", code, "newPassword", "Fresh-pass-2027");
    }

    private JsonNode register(String email) throws Exception {
        String phone = "+97798" + String.format("%08d", (long) (Math.random() * 100_000_000L));
        ResultActions result = post("/api/v1/auth/register", Map.of("email", email, "phone", phone, "fullName", "Sita Customer", "password", PASSWORD), null)
                .andExpect(status().isCreated());
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("data");
    }

    private ResultActions post(String url, Object body, String bearer) throws Exception {
        var request = MockMvcRequestBuilders.post(url).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        if (bearer != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
        }
        return mvc.perform(request);
    }

    private static String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }
}
