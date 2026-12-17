package com.multivendor.marketplace.shared.persistence.tenant;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.tenant.TenantErrorCode;

/**
 * No database connection for the marketplace came free in time on this instance (its share is in use, or the
 * instance's whole budget is): 503 with {@code Retry-After}, for this request only, in about two seconds rather
 * than after a long wait.
 */
public class MarketplaceBusyException extends BusinessException {

    public MarketplaceBusyException(String tenantKey, String why) {
        super(TenantErrorCode.MARKETPLACE_BUSY, "Marketplace " + tenantKey + ": " + why);
    }
}
