package com.multivendor.marketplace.catalog.commission;

import com.multivendor.marketplace.catalog.CatalogErrorCode;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements;
import java.math.BigDecimal;
import org.springframework.stereotype.Component;

/** The commission range the super-admin allows the current marketplace (settings COMMISSION_MIN_BPS and COMMISSION_MAX_BPS). */
@Component
public class CommissionBounds {

    private final TenantEntitlements entitlements;

    public CommissionBounds(TenantEntitlements entitlements) {
        this.entitlements = entitlements;
    }

    /** For a rate being set now: refused when outside the range. */
    public void require(int rateBps) {
        int[] range = entitlements.current().commissionBounds();
        if (rateBps < range[0] || rateBps > range[1]) {
            throw new BusinessException(CatalogErrorCode.COMMISSION_OUT_OF_BOUNDS,
                    "Commission must be between " + percent(range[0]) + "% and " + percent(range[1]) + "% in this marketplace.");
        }
    }

    /** For a rate set earlier: if the range has since narrowed, checkout uses its nearest edge. */
    public int clamp(int rateBps) {
        int[] range = entitlements.current().commissionBounds();
        return Math.max(range[0], Math.min(range[1], rateBps));
    }

    public int[] range() {
        return entitlements.current().commissionBounds();
    }

    static String percent(int bps) {
        return BigDecimal.valueOf(bps, 2).stripTrailingZeros().toPlainString();
    }
}
