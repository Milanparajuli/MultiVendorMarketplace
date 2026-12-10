package com.multivendor.marketplace.shared.kernel.tenant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/** Enforces {@link RequiresFeature} before the controller runs. Platform-level requests have no plan: refused. */
public class RequiresFeatureInterceptor implements HandlerInterceptor {

    private final TenantEntitlements entitlements;

    public RequiresFeatureInterceptor(TenantEntitlements entitlements) {
        this.entitlements = entitlements;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (handler instanceof HandlerMethod method) {
            RequiresFeature required = AnnotatedElementUtils.findMergedAnnotation(method.getMethod(), RequiresFeature.class);
            if (required == null) {
                required = AnnotatedElementUtils.findMergedAnnotation(method.getBeanType(), RequiresFeature.class);
            }
            if (required != null) {
                entitlements.require(required.value());
            }
        }
        return true;
    }
}
