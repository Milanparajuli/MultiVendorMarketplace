package com.multivendor.marketplace.communication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.multivendor.marketplace.communication.dispatch.Dispatcher;
import com.multivendor.marketplace.communication.channel.DeliveryException;
import com.multivendor.marketplace.communication.channel.EmailMessage;
import com.multivendor.marketplace.communication.channel.MailGateway;
import com.multivendor.marketplace.shared.kernel.security.Role;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
import tools.jackson.databind.json.JsonMapper;

/** One-time codes: sending, limits, checking, and that only auth-service may use them. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(CommunicationTestSupport.class)
class OneTimeCodeIntegrationTest {

    private static final Pattern CODE = Pattern.compile("\\b([0-9]{6})\\b");

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;
    @MockitoBean
    MailGateway mail;
    @Autowired
    Dispatcher dispatcher;

    UUID user;

    @BeforeEach
    void newUser() {
        user = UUID.randomUUID();
        jdbc.sql("delete from work_items").update();
        jdbc.sql("delete from mail_outbox").update();
        reset(mail);
    }

    @org.junit.jupiter.api.BeforeEach
    void mailServer() {
        CommunicationTestSupport.mailServer(jdbc);
    }

    @Test
    void aCodeIsEmailedOnceAMinuteAndWorksOnce() throws Exception {
        send("PASSWORD_RESET").andExpect(status().isOk()).andExpect(jsonPath("$.data.expiresAt").exists());
        String code = lastCode();
        // Only a keyed hash is stored.
        String stored = jdbc.sql("select code_hash from one_time_codes where user_id = :u").param("u", user).query(String.class).single();
        assertThat(stored).hasSize(64).doesNotContain(code);

        send("PASSWORD_RESET").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("CODE_RECENTLY_SENT"));
        // A reset code does not verify an email.
        verifyCode("EMAIL_VERIFICATION", code).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("CODE_INVALID"));
        verifyCode("PASSWORD_RESET", code.equals("000000") ? "111111" : "000000").andExpect(jsonPath("$.code").value("CODE_INVALID"));
        verifyCode("PASSWORD_RESET", code).andExpect(status().isOk());
        verifyCode("PASSWORD_RESET", code).andExpect(jsonPath("$.code").value("CODE_INVALID"));   // used up
    }

    @Test
    void fiveWrongGuessesEndTheCode() throws Exception {
        send("EMAIL_VERIFICATION").andExpect(status().isOk());
        String code = lastCode();
        String wrong = code.equals("123456") ? "654321" : "123456";
        for (int i = 1; i <= 4; i++) {
            verifyCode("EMAIL_VERIFICATION", wrong).andExpect(jsonPath("$.code").value("CODE_INVALID"));
        }
        verifyCode("EMAIL_VERIFICATION", wrong).andExpect(jsonPath("$.code").value("CODE_ATTEMPTS_EXCEEDED"));
        verifyCode("EMAIL_VERIFICATION", code).andExpect(jsonPath("$.code").value("CODE_ATTEMPTS_EXCEEDED"));
    }

    @Test
    void atMostFiveCodesAnHour() throws Exception {
        for (int i = 0; i < 5; i++) {
            jdbc.sql("""
                            insert into one_time_codes (id, purpose, user_id, code_hash, expires_at, created_at)
                            values (gen_random_uuid(), 'PASSWORD_RESET', :u, repeat('a', 64), now() - interval '20 minutes',
                                    now() - interval '30 minutes')""").param("u", user).update();
        }
        send("PASSWORD_RESET").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("CODE_SEND_LIMIT"));
    }

    @Test
    void theRequestDoesNotWaitForTheMailServer() throws Exception {
        doThrow(new DeliveryException("down")).when(mail).send(any());
        send("PASSWORD_RESET").andExpect(status().isOk());
        verify(mail, org.mockito.Mockito.never()).send(any());
        dispatcher.runOnce();
        // Kept for a retry, and only in sealed form.
        String waiting = jdbc.sql("select sealed from mail_outbox").query(String.class).single();
        assertThat(waiting).doesNotContain("sita@shop.test");
        reset(mail);
        jdbc.sql("update work_items set next_attempt_at = now()").update();
        dispatcher.runOnce();
        lastCode();
        assertThat(jdbc.sql("select count(*) from mail_outbox").query(Long.class).single()).isZero();
    }

    @Test
    void onlyAuthServiceWithTheScopeMayUseCodes() throws Exception {
        String body = json.writeValueAsString(Map.of("purpose", "PASSWORD_RESET", "userId", user, "email", "a@shop.test"));
        for (String token : new String[]{CommunicationTestSupport.userToken(user, Role.ADMIN),
                CommunicationTestSupport.serviceToken("order-service", "internal")}) {
            mvc.perform(post("/internal/v1/codes").contentType(MediaType.APPLICATION_JSON).content(body)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isForbidden());
        }
        verifyCode("PASSWORD_RESET", "12345").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    private ResultActions send(String purpose) throws Exception {
        return mvc.perform(post("/internal/v1/codes").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("purpose", purpose, "userId", user, "email", "sita@shop.test", "fullName", "Sita")))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + CommunicationTestSupport.serviceToken("auth-service", "internal communication.codes")));
    }

    private ResultActions verifyCode(String purpose, String code) throws Exception {
        return mvc.perform(post("/internal/v1/codes/verify").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("purpose", purpose, "userId", user, "code", code)))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + CommunicationTestSupport.serviceToken("auth-service", "internal communication.codes")));
    }

    private String lastCode() {
        dispatcher.runOnce();
        ArgumentCaptor<EmailMessage> sent = ArgumentCaptor.forClass(EmailMessage.class);
        verify(mail, org.mockito.Mockito.atLeastOnce()).send(sent.capture());
        EmailMessage message = sent.getValue();
        assertThat(message.to()).isEqualTo("sita@shop.test");
        Matcher m = CODE.matcher(message.text());
        assertThat(m.find()).isTrue();
        assertThat(message.html()).contains(m.group(1));
        return m.group(1);
    }
}
