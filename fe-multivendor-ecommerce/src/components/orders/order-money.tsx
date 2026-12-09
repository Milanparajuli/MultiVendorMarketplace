import { formatCurrency } from "@/lib/utils";
import type { OrderView } from "@/lib/orders/order.types";

function Line({ label, value, strong, muted }: { label: string; value: string; strong?: boolean; muted?: boolean }) {
  return (
    <div className={`flex justify-between py-1 text-sm ${strong ? "font-semibold" : ""} ${muted ? "text-muted-foreground" : ""}`}>
      <dt>{label}</dt>
      <dd className="tabular-nums">{value}</dd>
    </div>
  );
}

/** The order's totals and what has been paid or refunded. */
export function OrderMoney({ order }: { order: OrderView }) {
  return (
    <dl>
      <Line label="Goods" value={formatCurrency(order.goodsSubtotal)} />
      {order.discountTotal > 0 && <Line label={`Discount${order.couponCode ? ` (${order.couponCode})` : ""}`} value={`− ${formatCurrency(order.discountTotal)}`} />}
      <Line label="Delivery" value={formatCurrency(order.deliveryCharge)} />
      <div className="my-1 border-t" />
      <Line label="Total" value={formatCurrency(order.totalPayable)} strong />
      <Line label="Paid" value={formatCurrency(order.verifiedPaid)} muted />
      {order.refunded > 0 && <Line label="Refunded" value={formatCurrency(order.refunded)} muted />}
      {order.balanceDue > 0 && <Line label="Still to pay" value={formatCurrency(order.balanceDue)} strong />}
      {order.refundDue > 0 && <Line label="To refund" value={formatCurrency(order.refundDue)} strong />}
    </dl>
  );
}
