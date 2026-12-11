package com.multivendor.marketplace.order.orders;

import com.multivendor.marketplace.order.OrderErrorCode;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What a store prints to ship its part of an order: a packing slip (what goes in the parcel) and a shipping label
 * (who receives it and what the courier collects). The recipient's name, phone and address are shown only for parts
 * that are ready to go out or on their way (ACCEPTED, DISPATCHED, DELIVERY_FAILED), and each print is audited.
 *
 * <p>Cash on delivery: the courier collects this part's goods total; the order's delivery charge is collected with the
 * order's first store part still open (lowest part number), so it is collected once.
 */
@Component
public class ShippingLabels {

    static final int MAX_PER_PRINT = 50;
    private static final Set<VendorOrderStatus> PRINTABLE = EnumSet.of(VendorOrderStatus.ACCEPTED, VendorOrderStatus.DISPATCHED,
            VendorOrderStatus.DELIVERY_FAILED);

    private final CustomerOrderRepository orders;
    private final VendorAccess access;
    private final AuditTrail audit;
    private final TransactionTemplate tx;

    public ShippingLabels(CustomerOrderRepository orders, VendorAccess access, AuditTrail audit, PlatformTransactionManager transactionManager) {
        this.orders = orders;
        this.access = access;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public record LabelItem(String sku, String productTitle, String variantName, int quantity, BigDecimal unitPrice, BigDecimal lineTotal) {
    }

    /** collectAmount = collectGoods + collectDelivery; zero for prepaid orders. */
    public record ShippingLabel(UUID vendorOrderId, String vendorOrderNumber, String customerOrderNumber, String storeName,
                                VendorOrderStatus status, Instant placedAt, OrderViews.ShippingAddress shipTo, String paymentMethod,
                                boolean cashOnDelivery, BigDecimal goodsTotal, BigDecimal collectGoods, BigDecimal collectDelivery,
                                BigDecimal collectAmount, int units, List<LabelItem> items) {
    }

    public List<ShippingLabel> labels(UUID vendorId, List<UUID> vendorOrderIds) {
        UUID actor = access.require(vendorId, OrderService.PERMISSION);
        if (vendorOrderIds.isEmpty() || vendorOrderIds.size() > MAX_PER_PRINT) {
            throw BusinessException.invalidField("ids", "Size", "between 1 and " + MAX_PER_PRINT + " orders per print");
        }
        return tx.execute(status -> {
            List<ShippingLabel> out = new ArrayList<>();
            for (UUID id : vendorOrderIds.stream().distinct().toList()) {
                UUID orderId = orders.findIdByVendorOrderId(id).orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
                CustomerOrder order = orders.findById(orderId).orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
                VendorOrder part = order.vendorOrder(id).filter(p -> p.getVendorId().equals(vendorId))
                        .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
                if (!PRINTABLE.contains(part.getStatus())) {
                    throw new BusinessException(OrderErrorCode.LABEL_NOT_AVAILABLE,
                            "Order " + part.getOrderNumber() + " cannot be shipped yet: accept it first.");
                }
                out.add(label(order, part));
                audit.record("SHIPPING_LABEL_PRINTED", "VENDOR_ORDER", id, Map.of("vendorId", vendorId, "by", actor.toString()));
            }
            return out;
        });
    }

    static ShippingLabel label(CustomerOrder order, VendorOrder part) {
        boolean cod = order.getPaymentMethod() == PaymentMethod.CASH_ON_DELIVERY;
        String first = order.getVendorOrders().stream().filter(v -> v.getStatus().active())
                .map(VendorOrder::getOrderNumber).min(Comparator.naturalOrder()).orElse(part.getOrderNumber());
        BigDecimal goods = part.netAmount();
        BigDecimal collectGoods = cod ? goods : BigDecimal.ZERO;
        BigDecimal collectDelivery = !cod ? BigDecimal.ZERO : part.getDeliveryCharge() == null
                ? (first.equals(part.getOrderNumber()) ? order.getDeliveryCharge() : BigDecimal.ZERO)
                // Priced by distance: each parcel collects its own delivery; the first also collects any cancelled part's.
                : part.getDeliveryCharge().add(!first.equals(part.getOrderNumber()) ? BigDecimal.ZERO
                : order.getVendorOrders().stream().filter(v -> !v.getStatus().active() && v.getDeliveryCharge() != null)
                .map(VendorOrder::getDeliveryCharge).reduce(BigDecimal.ZERO, BigDecimal::add));
        List<LabelItem> items = part.getItems().stream().map(i -> new LabelItem(i.getSku(), i.getProductTitle(), i.getVariantName(),
                i.getQuantity(), i.getUnitPrice(), i.getLineTotal())).toList();
        return new ShippingLabel(part.getId(), part.getOrderNumber(), order.getOrderNumber(), part.getVendorName(), part.getStatus(),
                order.getPlacedAt(), new OrderViews.ShippingAddress(order.getShipRecipient(), order.getShipPhone(), order.getShipProvince(),
                order.getShipDistrict(), order.getShipCity(), order.getShipArea(), order.getShipLandmark()),
                order.getPaymentMethod().name(), cod, goods, collectGoods, collectDelivery, collectGoods.add(collectDelivery),
                items.stream().mapToInt(LabelItem::quantity).sum(), items);
    }
}
