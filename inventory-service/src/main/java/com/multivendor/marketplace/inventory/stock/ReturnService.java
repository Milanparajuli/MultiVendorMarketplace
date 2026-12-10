package com.multivendor.marketplace.inventory.stock;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.inventory.InventoryErrorCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.UUID;

/**
 * Returned units after inspection (guide 5.6): resaleable units go back on sale, damaged ones are recorded
 * and never sold. Each (return reference, variant) is counted once; the database enforces it.
 */
@Service
public class ReturnService {

    private final StockLedger ledger;
    private final AuditTrail audit;
    private final TransactionTemplate tx;

    public ReturnService(StockLedger ledger, AuditTrail audit, PlatformTransactionManager transactionManager) {
        this.ledger = ledger;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public StockLevels recordReturn(String reference, UUID variantId, int quantity, boolean resaleable) {
        String actor = CurrentUser.actorOrSystem();
        try {
            return tx.execute(status -> {
                StockLevels before = ledger.lockOne(variantId);
                StockLevels after = resaleable
                        ? ledger.record(before, quantity, 0, 0, MovementType.RETURN_RESTOCK, null, reference, actor)
                        : ledger.record(before, 0, 0, quantity, MovementType.RETURN_DAMAGED, null, reference, actor);
                audit.record("STOCK_RETURN_RECORDED", "STOCK_ITEM", variantId,
                        Map.of("reference", reference, "quantity", quantity, "resaleable", resaleable));
                return after;
            });
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(InventoryErrorCode.RETURN_ALREADY_RECORDED);
        }
    }
}
