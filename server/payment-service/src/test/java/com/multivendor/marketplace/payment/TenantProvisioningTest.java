package com.multivendor.marketplace.payment;

import com.multivendor.marketplace.common.test.TenantProvisioningCheck;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** A new marketplace gets its schema here when tenant-service announces it. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(PaymentTestSupport.class)
class TenantProvisioningTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;

    @Test
    void aNewMarketplaceIsSetUpWhenTenantServiceAnnouncesIt() throws Exception {
        // Replace audit_log with a domain table once the service has one.
        TenantProvisioningCheck.newMarketplaceIsSetUp(mvc, jdbc,
                PaymentTestSupport.serviceToken("tenant-service", "internal events.deliver"), "audit_log");
    }
}
