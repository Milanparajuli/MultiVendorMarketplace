import { ProductThumb } from "@/components/shared/product-thumb";
import { VENDOR_ORDER_STATUS } from "@/components/shared/order-status";
import { StatusBadge } from "@/components/shared/status-badge";
import type { OrderItem, VendorOrder } from "@/lib/orders/order.types";
import { formatCurrency, formatDateTime } from "@/lib/utils";

/** One store's part of an order: its items, state and dates. `actions` are the viewer's buttons for it; `itemActions` for each item. */
export function VendorOrderCard({ part, actions, itemActions }: { part: VendorOrder; actions?: React.ReactNode; itemActions?: (item: OrderItem) => React.ReactNode }) {
  const when = part.deliveredAt ?? part.dispatchedAt ?? part.acceptedAt ?? part.cancelledAt;
  return (
    <section className="space-y-4 rounded-2xl border bg-card p-5 shadow-sm">
      <header className="flex flex-wrap items-start justify-between gap-2">
        <div>
          <p className="font-medium">{part.vendorName}</p>
          <p className="text-xs text-muted-foreground">
            {part.orderNumber}
            {when ? ` · ${formatDateTime(when)}` : part.acceptanceDueAt ? ` · store must accept by ${formatDateTime(part.acceptanceDueAt)}` : ""}
            {part.deliveryAttempts > 0 ? ` · ${part.deliveryAttempts} delivery attempt${part.deliveryAttempts === 1 ? "" : "s"}` : ""}
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <StatusBadge value={part.status} map={VENDOR_ORDER_STATUS} />
          {actions}
        </div>
      </header>
      {part.cancelReason && <p className="rounded-lg bg-muted px-3 py-2 text-sm">{part.cancelledBy ? `${part.cancelledBy}: ` : ""}{part.cancelReason}</p>}
      <ul className="divide-y">
        {part.items.map((item) => (
          <li key={item.variantId} className="flex items-center gap-3 py-2.5">
            <ProductThumb src={item.imageUrl} alt="" className="size-12 shrink-0" />
            <div className="min-w-0 flex-1">
              <p className="truncate text-sm font-medium">{item.productTitle}</p>
              <p className="truncate text-xs text-muted-foreground">{item.variantName} · {item.quantity} × {formatCurrency(item.unitPrice)}</p>
            </div>
            <p className="text-sm tabular-nums">{formatCurrency(item.lineTotal)}</p>
            {itemActions?.(item)}
          </li>
        ))}
      </ul>
      <p className="flex justify-between border-t pt-3 text-sm"><span className="text-muted-foreground">This store&apos;s total</span><span className="font-medium tabular-nums">{formatCurrency(part.netAmount)}</span></p>
    </section>
  );
}
