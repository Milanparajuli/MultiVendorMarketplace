"use client";

import { ArrowLeft, CheckCircle2, XCircle } from "lucide-react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useState } from "react";
import { OrderMoney } from "@/components/orders/order-money";
import { ShippingAddressBlock } from "@/components/orders/shipping-address";
import { VendorOrderCard } from "@/components/orders/vendor-order-card";
import { PageHeader } from "@/components/layout/page-header";
import { EmptyState } from "@/components/shared/empty-state";
import { ORDER_STATUS, PAYMENT_METHOD_LABEL, PAYMENT_STATUS, VENDOR_ORDER_STATUS } from "@/components/shared/order-status";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { ReasonDialog } from "@/components/shared/reason-dialog";
import { StatusBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { privateRoutePath } from "@/config/route-paths";
import { CANCELLABLE } from "@/lib/orders/order.types";
import { formatDateTime } from "@/lib/utils";
import { customerOrderAPI } from "../_service/customer-order.api";
import { useMyOrder, useMyOrderAction } from "../_service/customer-order.query";
import { useMyReturns } from "@/components/returns/use-returns";
import { unitsLeft } from "@/lib/returns/returns";
import { MyReturnList } from "./my-returns";
import { PaymentPanel } from "./payment-panel";
import { ReturnDialog } from "./return-dialog";

export function MyOrderView({ orderId }: { orderId: string }) {
  const placed = useSearchParams().get("placed") === "1";
  const order = useMyOrder(orderId);
  const cancel = useMyOrderAction(orderId, customerOrderAPI.cancel, (reason: string) => ({ body: { reason } }));
  const returns = useMyReturns(orderId);
  // When the page was opened: return buttons hide once an item's window has closed.
  const [openedAt] = useState(() => Date.now());
  const cancelPart = useMyOrderAction(orderId, customerOrderAPI.cancelPart, (v: { vendorOrderId: string; reason: string }) => ({ pathParams: { vendorOrderId: v.vendorOrderId }, body: { reason: v.reason } }));

  if (order.isLoading) return <PageSkeleton />;
  if (!order.data) return <EmptyState title="Order not found" action={<Button asChild><Link href={privateRoutePath.account.orders}>Your orders</Link></Button>} />;
  const o = order.data;
  const open = o.vendorOrders.filter((p) => p.status !== "CANCELLED" && p.status !== "REJECTED");
  const wholeCancellable = open.length > 0 && open.every((p) => CANCELLABLE.includes(p.status));

  return (
    <>
      <Button variant="ghost" size="sm" className="-ml-2 self-start" asChild>
        <Link href={privateRoutePath.account.orders}><ArrowLeft /> Orders</Link>
      </Button>
      {placed && (
        <div className="flex items-start gap-3 rounded-2xl border border-emerald-500/30 bg-emerald-500/10 p-4">
          <CheckCircle2 className="mt-0.5 size-5 text-emerald-600" />
          <div>
            <p className="font-medium">Thank you, your order is placed.</p>
            <p className="text-sm text-muted-foreground">Each store confirms its part. Follow its progress here.</p>
          </div>
        </div>
      )}
      <PageHeader
        title={o.orderNumber}
        description={`Placed ${formatDateTime(o.placedAt)} · ${PAYMENT_METHOD_LABEL[o.paymentMethod] ?? o.paymentMethod}`}
        actions={
          <>
            <StatusBadge value={o.status} map={ORDER_STATUS} className="h-7 px-3" />
            <StatusBadge value={o.paymentStatus} map={PAYMENT_STATUS} className="h-7 px-3" />
            {wholeCancellable && (
              <ReasonDialog trigger={<Button variant="outline" size="sm"><XCircle /> Cancel order</Button>} title="Cancel this order?"
                description="Every store's part is cancelled. Anything you paid becomes due back to you." confirmLabel="Cancel order" destructive label="Why are you cancelling?"
                isPending={cancel.isPending} onSubmit={(reason) => cancel.mutateAsync(reason)} />
            )}
          </>
        }
      />
      {o.cancelReason && <p className="rounded-xl border bg-card px-4 py-3 text-sm"><span className="font-medium">Cancelled: </span>{o.cancelReason}</p>}
      <div className="grid gap-4 xl:grid-cols-[minmax(0,2fr)_minmax(0,1fr)] xl:gap-6">
        <div className="grid content-start gap-4">
          {o.vendorOrders.map((p) => (
            <VendorOrderCard key={p.id} part={p} itemActions={(item) => {
              if (p.status !== "DELIVERED" || !item.returnWindowEndsAt || Date.parse(item.returnWindowEndsAt) <= openedAt) return null;
              const left = unitsLeft(item.quantity, item.variantId, p.id, returns.data ?? []);
              return left > 0 ? <ReturnDialog vendorOrderId={p.id} item={item} left={left} /> : null;
            }} actions={
              CANCELLABLE.includes(p.status) && open.length > 1 ? (
                <ReasonDialog trigger={<Button variant="ghost" size="sm">Cancel this part</Button>} title={`Cancel the items from ${p.vendorName}?`}
                  description="The rest of your order goes ahead. Your total drops by this part's value." confirmLabel="Cancel part" destructive label="Why are you cancelling?"
                  isPending={cancelPart.isPending} onSubmit={(reason) => cancelPart.mutateAsync({ vendorOrderId: p.id, reason })} />
              ) : null
            } />
          ))}
          {(returns.data?.length ?? 0) > 0 && (
            <section className="space-y-2">
              <h2 className="font-medium">Returns</h2>
              <MyReturnList rows={returns.data ?? []} />
            </section>
          )}
        </div>
        <div className="grid content-start gap-4">
          <PaymentPanel order={o} />
          <section className="rounded-2xl border bg-card p-5 shadow-sm">
            <h2 className="mb-2 text-sm font-medium text-muted-foreground">Total</h2>
            <OrderMoney order={o} />
          </section>
          <section className="rounded-2xl border bg-card p-5 shadow-sm">
            <h2 className="mb-2 text-sm font-medium text-muted-foreground">Delivering to</h2>
            <ShippingAddressBlock address={o.shippingAddress} />
          </section>
          <section className="rounded-2xl border bg-card p-5 shadow-sm">
            <h2 className="mb-2 text-sm font-medium text-muted-foreground">Updates</h2>
            <ol className="space-y-2 text-sm">
              {[...o.history].reverse().map((h, i) => (
                <li key={`${h.at}-${i}`}>
                  <p>{h.vendorOrderNumber ? `${h.vendorOrderNumber}: ` : ""}{VENDOR_ORDER_STATUS[h.toStatus]?.label ?? ORDER_STATUS[h.toStatus]?.label ?? h.toStatus.replace(/_/g, " ").toLowerCase()}</p>
                  <p className="text-xs text-muted-foreground">{formatDateTime(h.at)}{h.reason ? ` · ${h.reason}` : ""}</p>
                </li>
              ))}
            </ol>
          </section>
        </div>
      </div>
    </>
  );
}
