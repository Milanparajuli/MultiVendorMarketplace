package com.multivendor.marketplace.catalog.web;

import com.multivendor.marketplace.catalog.commission.CommissionBounds;
import com.multivendor.marketplace.catalog.product.ProductService;
import com.multivendor.marketplace.catalog.query.CommissionQueryMapper;
import com.multivendor.marketplace.catalog.query.CommissionQueryMapper.StoreRateRow;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** What a store pays the marketplace. */
@RestController
public class VendorCommissionController {

    private final CommissionQueryMapper queries;
    private final CommissionBounds bounds;
    private final VendorAccess access;
    private final Clock clock;
    private final TransactionTemplate tx;

    public VendorCommissionController(CommissionQueryMapper queries, CommissionBounds bounds, VendorAccess access, Clock clock,
                                      PlatformTransactionManager transactionManager) {
        this.queries = queries;
        this.bounds = bounds;
        this.access = access;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setReadOnly(true);
    }

    /**
     * The commission this store pays in each open category right now (basis points: 100 = 1%), what decided it
     * ({@code source}: STORE_CATEGORY, STORE, CATEGORY or MARKETPLACE rule, or CATEGORY_RATE) and until when. Orders
     * keep the rate they were placed with. Needs MANAGE_PRODUCTS for the store.
     */
    @GetMapping("/api/v1/catalog/vendors/{vendorId}/commission-rates")
    public ApiResponse<List<StoreRateRow>> rates(@PathVariable UUID vendorId) {
        access.require(vendorId, ProductService.PERMISSION);
        List<StoreRateRow> rows = tx.execute(status -> queries.findStoreRates(vendorId, clock.instant()));
        return ApiResponse.ok(rows.stream().map(r -> new StoreRateRow(r.categoryId(), r.categoryPath(), bounds.clamp(r.rateBps()),
                r.source(), r.ruleId(), r.until())).toList(), "Commission rates loaded.");
    }
}
