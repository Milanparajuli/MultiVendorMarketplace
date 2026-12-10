package com.multivendor.marketplace.transfer;

import com.multivendor.marketplace.shared.test.TenantProvisioningCheck;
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
@Import(TransferTestSupport.class)
class TenantProvisioningTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;

    @Test
    void aNewMarketplaceIsSetUpWhenTenantServiceAnnouncesIt() throws Exception {
        TenantProvisioningCheck.newMarketplaceIsSetUp(mvc, jdbc,
                TransferTestSupport.serviceToken("tenant-service", "internal events.deliver"), "transfers");
    }
}
