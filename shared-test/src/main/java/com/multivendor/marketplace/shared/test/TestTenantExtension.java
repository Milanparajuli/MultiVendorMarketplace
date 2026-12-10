package com.multivendor.marketplace.shared.test;

import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Runs each test with the test marketplace current, so direct calls to services and SQL from the test reach its
 * schema. Registered automatically (see META-INF/services) when a service enables extension auto-detection.
 */
public class TestTenantExtension implements BeforeEachCallback, AfterEachCallback {

    private static final ExtensionContext.Namespace NS = ExtensionContext.Namespace.create(TestTenantExtension.class);

    @Override
    public void beforeEach(ExtensionContext context) {
        context.getStore(NS).put("scope", TenantContext.open(TestTenant.KEY));
    }

    @Override
    public void afterEach(ExtensionContext context) {
        TenantContext.Scope scope = context.getStore(NS).remove("scope", TenantContext.Scope.class);
        if (scope != null) {
            scope.close();
        }
        // A test that restricted the plan must not affect the next one.
        boolean springTest = org.springframework.core.annotation.AnnotatedElementUtils.hasAnnotation(context.getRequiredTestClass(),
                org.springframework.boot.test.context.SpringBootTest.class);
        if (springTest) {
            org.springframework.test.context.junit.jupiter.SpringExtension.getApplicationContext(context)
                    .getBeanProvider(TestTenant.class).ifAvailable(TestTenant::reset);
        }
    }
}
