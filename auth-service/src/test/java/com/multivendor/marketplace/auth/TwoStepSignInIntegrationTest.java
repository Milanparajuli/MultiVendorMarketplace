package com.multivendor.marketplace.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.multivendor.marketplace.auth.twofactor.Totp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Two-step sign-in with an authenticator app: setting it up, signing in with it, recovery codes, and the admin reset. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AuthTestSupport.class)
class TwoStepSignInIntegrationTest {

    static final String PASSWORD = "Sita-pass-2026";
    static final String ME = "/api/v1/users/me/two-step";

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcClient jdbc;
    @MockitoBean
    com.multivendor.marketplace.auth.client.CommunicationCodesClient codes;
    @MockitoBean
    com.multivendor.marketplace.auth.client.OrderStandingClient orders;

    @Test
    void anAccountWithTwoStepOnNeedsACodeFromItsAppOrARecoveryCodeAfterThePassword() throws Exception {
        String email = "user-" + UUID.randomUUID() + "@example.com";
        JsonNode session = data(send("POST", "/api/v1/auth/register", Map.of("email", email, "phone", phone(), "fullName", "Sita Customer", "password", PASSWORD), null)
                .andExpect(status().isCreated()));
        String token = session.get("accessToken").asString();
        UUID userId = UUID.fromString(session.get("user").get("id").asString());
        send("GET", ME, null, token).andExpect(jsonPath("$.data.enabled").value(false));

        // Setting up needs the password; nothing changes at sign-in until a code from the app confirms it.
        send("POST", ME + "/setup", Map.of("password", "wrong-one"), token).andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_INCORRECT"));
        JsonNode setup = data(send("POST", ME + "/setup", Map.of("password", PASSWORD, "label", "Himal Bazaar"), token).andExpect(status().isOk()));
        String secret = setup.get("secret").asString();
        assertThat(setup.get("otpauthUri").asString()).startsWith("otpauth://totp/Himal%20Bazaar:" + email.replace("@", "%40") + "?secret=" + secret);
        assertThat(jdbc.sql("select secret_encrypted from user_two_factor where user_id = :u").param("u", userId).query(String.class).single())
                .startsWith("v1:").doesNotContain(secret);
        assertThat(data(signIn(email)).has("accessToken")).isTrue();

        long step = Totp.step(Instant.now());
        send("POST", ME + "/enable", Map.of("code", "000000".equals(Totp.codeAt(secret, step)) ? "111111" : "000000"), token)
                .andExpect(jsonPath("$.code").value("TWO_STEP_CODE_INVALID"));
        JsonNode enabled = data(send("POST", ME + "/enable", Map.of("code", Totp.codeAt(secret, step)), token).andExpect(status().isOk()));
        List<String> recovery = new ArrayList<>();
        enabled.get("codes").forEach(c -> recovery.add(c.asString()));
        assertThat(recovery).hasSize(10).allMatch(c -> c.matches("[a-z2-9]{5}-[a-z2-9]{5}"));
        send("GET", ME, null, token).andExpect(jsonPath("$.data.enabled").value(true)).andExpect(jsonPath("$.data.recoveryCodesLeft").value(10));

        // The password alone gives no session now: a challenge to answer with a code.
        JsonNode needed = data(signIn(email));
        assertThat(needed.get("twoStepRequired").asBoolean()).isTrue();
        assertThat(needed.has("accessToken")).isFalse();
        String challenge = needed.get("challengeToken").asString();
        // The code that turned it on cannot be used again.
        code(challenge, Totp.codeAt(secret, step)).andExpect(jsonPath("$.code").value("TWO_STEP_CODE_INVALID"));
        JsonNode signedIn = data(code(challenge, Totp.codeAt(secret, step + 1)).andExpect(status().isOk()));
        assertThat(signedIn.get("accessToken").asString()).isNotBlank();
        assertThat(signedIn.get("user").get("id").asString()).isEqualTo(userId.toString());
        code(challenge, Totp.codeAt(secret, step + 1)).andExpect(jsonPath("$.code").value("TWO_STEP_SIGN_IN_EXPIRED"));
        code("made-up-challenge", "123456").andExpect(status().isUnauthorized());
        assertThat(jdbc.sql("select payload ->> 'method' from outbox_events where event_type = 'auth.signed-in' and aggregate_id = :id order by occurred_at desc limit 1")
                .param("id", userId.toString()).query(String.class).single()).isEqualTo("TWO_STEP");

        // A recovery code works once, written any way.
        code(data(signIn(email)).get("challengeToken").asString(), " " + recovery.getFirst().toUpperCase() + " ").andExpect(status().isOk());
        code(data(signIn(email)).get("challengeToken").asString(), recovery.getFirst()).andExpect(jsonPath("$.code").value("TWO_STEP_CODE_INVALID"));
        send("GET", ME, null, token).andExpect(jsonPath("$.data.recoveryCodesLeft").value(9));

        // New recovery codes need the password and a code; the old ones stop working.
        send("POST", ME + "/recovery-codes", Map.of("password", PASSWORD, "code", "999999"), token).andExpect(jsonPath("$.code").value("TWO_STEP_CODE_INVALID"));
        JsonNode renewed = data(send("POST", ME + "/recovery-codes", Map.of("password", PASSWORD, "code", recovery.get(1)), token).andExpect(status().isOk()));
        send("POST", ME + "/disable", Map.of("password", PASSWORD, "code", recovery.get(2)), token).andExpect(jsonPath("$.code").value("TWO_STEP_CODE_INVALID"));

        // An administrator can turn it off for someone who lost their phone; then the password is enough again.
        String admin = data(send("POST", "/api/v1/auth/login", Map.of("email", AuthTestSupport.ADMIN_EMAIL, "password", AuthTestSupport.ADMIN_PASSWORD), null))
                .get("accessToken").asString();
        send("DELETE", "/api/v1/admin/users/" + userId + "/two-step", null, token).andExpect(status().isForbidden());
        send("GET", "/api/v1/admin/users/" + userId + "/two-step", null, admin).andExpect(jsonPath("$.data.enabled").value(true));
        send("DELETE", "/api/v1/admin/users/" + userId + "/two-step", null, admin).andExpect(status().isOk());
        send("DELETE", "/api/v1/admin/users/" + userId + "/two-step", null, admin).andExpect(jsonPath("$.code").value("TWO_STEP_NOT_ON"));
        assertThat(data(signIn(email)).has("accessToken")).isTrue();

        // Set up again and turned off by the user, with the password and a recovery code.
        secret = data(send("POST", ME + "/setup", Map.of("password", PASSWORD), token)).get("secret").asString();
        JsonNode again = data(send("POST", ME + "/enable", Map.of("code", Totp.codeAt(secret, Totp.step(Instant.now()))), token).andExpect(status().isOk()));
        assertThat(renewed.get("codes").get(0).asString()).isNotEqualTo(again.get("codes").get(0).asString());
        send("POST", ME + "/disable", Map.of("password", PASSWORD, "code", again.get("codes").get(0).asString()), token).andExpect(status().isOk());
        assertThat(data(signIn(email)).has("accessToken")).isTrue();
    }

    @Test
    void wrongCodesCountTowardsTheLockoutLikeWrongPasswords() throws Exception {
        String email = "user-" + UUID.randomUUID() + "@example.com";
        String token = data(send("POST", "/api/v1/auth/register", Map.of("email", email, "phone", phone(), "fullName", "Ram Customer", "password", PASSWORD), null))
                .get("accessToken").asString();
        String secret = data(send("POST", ME + "/setup", Map.of("password", PASSWORD), token)).get("secret").asString();
        send("POST", ME + "/enable", Map.of("code", Totp.codeAt(secret, Totp.step(Instant.now()))), token).andExpect(status().isOk());

        String challenge = data(signIn(email)).get("challengeToken").asString();
        for (int i = 0; i < 4; i++) {
            code(challenge, "aaaaa-aaaaa").andExpect(jsonPath("$.code").value("TWO_STEP_CODE_INVALID"));
        }
        code(challenge, "aaaaa-aaaaa").andExpect(jsonPath("$.code").value("ACCOUNT_TEMPORARILY_LOCKED"));
        // Locked: even the password is refused now.
        signIn(email).andExpect(jsonPath("$.code").value("ACCOUNT_TEMPORARILY_LOCKED"));
    }

    private static String phone() {
        return "+97798" + String.format("%08d", (long) (Math.random() * 100_000_000L));
    }

    private ResultActions signIn(String email) throws Exception {
        return send("POST", "/api/v1/auth/login", Map.of("email", email, "password", PASSWORD), null);
    }

    private ResultActions code(String challenge, String code) throws Exception {
        return send("POST", "/api/v1/auth/login/code", Map.of("challengeToken", challenge, "code", code), null);
    }

    private JsonNode data(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("data");
    }

    private ResultActions send(String method, String url, Object body, String bearer) throws Exception {
        var request = MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(method), url);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        if (bearer != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
        }
        return mvc.perform(request);
    }
}
