package com.multivendor.marketplace.shared.kernel.tenant;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The endpoint (or every endpoint of the controller) is only available when the marketplace's plan includes
 * the feature; otherwise 403 FEATURE_NOT_IN_PLAN. Shown in the API documentation.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface RequiresFeature {
    Feature value();
}
