package com.multivendor.marketplace.communication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.multivendor.marketplace.communication.dispatch.Dispatcher;
import com.multivendor.marketplace.communication.channel.DeliveryException;
import com.multivendor.marketplace.communication.channel.EmailMessage;
import com.multivendor.marketplace.communication.channel.MailGateway;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/** The store team invitation email: queued, the link's secret after #, and only for vendor-service. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(CommunicationTestSupport.class)
class StoreInvitationEmailIntegrationTest {

    private static final String TOKEN = "a".repeat(40) + "B_-";

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @MockitoBean
    MailGateway mail;

    @Autowired
    Dispatcher dispatcher;

    @Autowired
    org.springframework.jdbc.core.simple.JdbcClient jdbc;

    @org.junit.jupiter.api.BeforeEach
    void emptyQueue() {
        jdbc.sql("delete from work_items").update();
        jdbc.sql("delete from mail_outbox").update();
    }

    @org.junit.jupiter.api.BeforeEach
    void mailServer() {
        CommunicationTestSupport.mailServer(jdbc);
    }

    @Test
    void theInvitationIsEmailedWithTheLinkSecretOutOfTheServerPath() throws Exception {
        send("internal communication.invitations").andExpect(status().isOk());
        dispatcher.runOnce();
        ArgumentCaptor<EmailMessage> email = ArgumentCaptor.forClass(EmailMessage.class);
        verify(mail).send(email.capture());
        assertThat(email.getValue().to()).isEqualTo("pema@shop.test");
        assertThat(email.getValue().subject()).contains("Pema Crafts invited you");
        assertThat(email.getValue().text()).contains("/join-store#" + TOKEN).contains("expires on");
        assertThat(email.getValue().toString()).doesNotContain(TOKEN);
    }

    @Test
    void onlyVendorServiceMaySendItAndTheMailServerIsNotWaitedFor() throws Exception {
        send("internal communication.codes").andExpect(status().isForbidden());
        verify(mail, never()).send(any());
        doThrow(new DeliveryException("down")).when(mail).send(any());
        send("internal communication.invitations").andExpect(status().isOk());
    }

    private ResultActions send(String scope) throws Exception {
        return mvc.perform(post("/internal/v1/invitations/store-team").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", "pema@shop.test", "storeName", "Pema Crafts", "token", TOKEN,
                        "expiresAt", Instant.now().plusSeconds(86400).toString())))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + CommunicationTestSupport.serviceToken("vendor-service", scope)));
    }
}
