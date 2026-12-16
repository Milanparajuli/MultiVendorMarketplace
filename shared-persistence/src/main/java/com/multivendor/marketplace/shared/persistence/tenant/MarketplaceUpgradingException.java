package com.multivendor.marketplace.shared.persistence.tenant;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.tenant.TenantErrorCode;

/** A marketplace's schema is behind this version of the service and could not be migrated now: 503 for it alone. */
public class MarketplaceUpgradingException extends BusinessException {

    public MarketplaceUpgradingException(String tenantKey, Throwable cause) {
        super(TenantErrorCode.MARKETPLACE_UPGRADING, "Marketplace " + tenantKey + " could not be migrated: " + cause.getMessage());
        initCause(cause);
    }
}
