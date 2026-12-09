package com.multivendor.marketplace.payment.provider;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EsewaGatewayTest {

    static final Credentials SANDBOX = new Credentials(java.util.UUID.randomUUID(), PaymentProvider.ESEWA, ProviderEnvironment.TEST,
            "EPAYTEST", "test-secret-key");

    /** Independent HMAC-SHA256, so the test does not reuse the code under test. */
    static String hmac(String secret, String message) throws Exception {
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(secret.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256"));
        return java.util.Base64.getEncoder().encodeToString(mac.doFinal(message.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    @Test
    void theFormSignsTotalReferenceAndProductCodeInThatOrder() throws Exception {
        java.util.UUID ref = java.util.UUID.randomUUID();
        String expected = hmac("test-secret-key", "total_amount=8500.5,transaction_uuid=" + ref + ",product_code=EPAYTEST");
        assertThat(EsewaGateway.sign("test-secret-key", "total_amount=8500.5,transaction_uuid=" + ref + ",product_code=EPAYTEST"))
                .isEqualTo(expected);
        assertThat(EsewaGateway.SIGNED_FIELDS).isEqualTo("total_amount,transaction_uuid,product_code");
    }

    @Test
    void aReturnIsAcceptedOnlyWithAValidSignatureOverItsSignedFields() throws Exception {
        EsewaGateway gateway = new EsewaGateway(null, null, null);
        java.util.UUID ref = java.util.UUID.randomUUID();
        String names = "transaction_code,status,total_amount,transaction_uuid,product_code,signed_field_names";
        String message = "transaction_code=000AWEO,status=COMPLETE,total_amount=1000.0,transaction_uuid=" + ref
                + ",product_code=EPAYTEST,signed_field_names=" + names;
        String json = "{\"transaction_code\":\"000AWEO\",\"status\":\"COMPLETE\",\"total_amount\":1000.0,\"transaction_uuid\":\"" + ref
                + "\",\"product_code\":\"EPAYTEST\",\"signed_field_names\":\"" + names + "\",\"signature\":\"" + hmac("test-secret-key", message) + "\"}";
        var body = gateway.decode(java.util.Base64.getEncoder().encodeToString(json.getBytes()));
        // The number is checked exactly as eSewa wrote it ("1000.0"), not as a reformatted value.
        assertThat(gateway.verify(SANDBOX, body).signatureValid()).isTrue();
        assertThat(gateway.verify(SANDBOX, body).reference()).isEqualTo(ref);

        var tampered = gateway.decode(java.util.Base64.getEncoder().encodeToString(json.replace("1000.0", "10.0").getBytes()));
        assertThat(gateway.verify(SANDBOX, tampered).signatureValid()).isFalse();
        var otherKey = new Credentials(SANDBOX.id(), PaymentProvider.ESEWA, ProviderEnvironment.TEST, "EPAYTEST", "another-secret");
        assertThat(gateway.verify(otherKey, body).signatureValid()).isFalse();
        // Signing only harmless fields does not count.
        String weak = "{\"status\":\"COMPLETE\",\"transaction_uuid\":\"" + ref + "\",\"signed_field_names\":\"status\",\"signature\":\""
                + hmac("test-secret-key", "status=COMPLETE") + "\"}";
        assertThat(gateway.verify(SANDBOX, gateway.decode(java.util.Base64.getEncoder().encodeToString(weak.getBytes()))).signatureValid()).isFalse();
        assertThatThrownBy(() -> gateway.decode("not base64 json")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void amountsAreSentWithoutTrailingZerosAndParsedWithCommas() {
        assertThat(EsewaGateway.text(new BigDecimal("8500.00"))).isEqualTo("8500");
        assertThat(EsewaGateway.text(new BigDecimal("8500.50"))).isEqualTo("8500.5");
        assertThatThrownBy(() -> EsewaGateway.text(new BigDecimal("1.005"))).isInstanceOf(ArithmeticException.class);
        assertThat(EsewaGateway.amount(tools.jackson.databind.node.JsonNodeFactory.instance.textNode("1,000.0"))).isEqualByComparingTo("1000");
    }

    @Test
    void khaltiAmountsAreExactPaisa() {
        assertThat(KhaltiGateway.paisa(new BigDecimal("1234.56"))).isEqualTo(123456L);
        assertThatThrownBy(() -> KhaltiGateway.paisa(new BigDecimal("0.001"))).isInstanceOf(ArithmeticException.class);
    }
}
