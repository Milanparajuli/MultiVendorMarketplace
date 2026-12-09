"use client";

import { ArrowLeft, RotateCcw, Undo2, XCircle } from "lucide-react";
import Link from "next/link";
import { OrderMoney } from "@/components/orders/order-money";
import { ShippingAddressBlock } from "@/components/orders/shipping-address";
import { VendorOrderCard } from "@/components/orders/vendor-order-card";
import { PageHeader } from "@/components/layout/page-header";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { ErrorState } from "@/components/shared/error-state";
import { ORDER_STATUS, PAYMENT_METHOD_LABEL, PAYMENT_STATUS } from "@/components/shared/order-status";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { ReasonDialog } from "@/components/shared/reason-dialog";
import { StatusBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { privateRoutePath } from "@/config/route-paths";
import { hasAnyRole } from "@/lib/auth/session-user";
import { CANCELLABLE, type VendorOrder } from "@/lib/orders/order.types";
import { formatDateTime } from "@/lib/utils";
import { useAuth } from "@/providers/auth-context";
import { orderAPI } from "../_service/order.api";
import { useAdminOrder, useOrderAction } from "../_service/order.query";
import { OrderPaymentsCard } from "../../_components/payments/order-payments-card";
import { DeliveryDialog } from "./delivery-dialog";

type CancelVars = { reason: string; vendorOrderId?: string };

export function OrderDetailView({ orderId }: { orderId: string }) {
  const { user } = useAuth();
  const operates = hasAnyRole(user, "ADMIN", "MODERATOR");
  const finance = hasAnyRole(user, "ADMIN", "FINANCE");
  const order = useAdminOrder(orderId);
  const cancel = useOrderAction(orderId, orderAPI.cancel, (v: CancelVars) => ({ body: { reason: v.reason, vendorOrderId: v.vendorOrderId ?? null } }));
  const reattempt = useOrderAction(orderId, orderAPI.reattempt, (vendorOrderId: string) => ({ pathParams: { vendorOrderId } }));
  const sendBack = useOrderAction(orderId, orderAPI.returnToVendor, (v: { vendorOrderId: string; reason: string }) => ({ pathParams: { vendorOrderId: v.vendorOrderId }, body: { reason: v.reason } }));

  if (order.isLoading) return <PageSkeleton />;
  if (!order.data) return <ErrorState onRetry={() => void order.refetch()} />;
  const o = order.data;
  const anyCancellable = o.vendorOrders.some((p) => CANCELLABLE.includes(p.status));

  const partActions = (p: VendorOrder) => {
    if (!operates) return null;
    if (CANCELLABLE.includes(p.status)) {
      return (
        <ReasonDialog trigger={<Button variant="ghost" size="sm"><XCircle /> Cancel part</Button>} title={`Cancel ${p.vendorName}'s part?`}
          description="The customer and the store are told. Anything paid for it is due back to the customer." confirmLabel="Cancel part" destructive
          isPending={cancel.isPending} onSubmit={(reason) => cancel.mutateAsync({ reason, vendorOrderId: p.id })} />
      );
    }
    if (p.status === "DISPATCHED") return <DeliveryDialog orderId={orderId} part={p} />;
    if (p.status === "DELIVERY_FAILED") {
      return (
        <>
          <ConfirmDialog trigger={<Button size="sm" variant="outline"><RotateCcw /> Try again</Button>} title="Send it out again?"
            description="The courier makes another delivery attempt." confirmLabel="Try again" onConfirm={() => reattempt.mutate(p.id)} />
          <ReasonDialog trigger={<Button size="sm" variant="ghost"><Undo2 /> Return to store</Button>} title="Return the goods to the store?"
            description="This part is cancelled and the goods go back to the store." confirmLabel="Return to store" destructive
            isPending={sendBack.isPending} onSubmit={(reason) => sendBack.mutateAsync({ vendorOrderId: p.id, reason })} />
        </>
      );
    }
    return null;
  };

  return (
    <>
      <Button variant="ghost" size="sm" className="-ml-2 self-start" asChild>
        <Link href={privateRoutePath.admin.orders}><ArrowLeft /> Orders</Link>
      </Button>
      <PageHeader
        title={o.orderNumber}
        description={`Placed ${formatDateTime(o.placedAt)} · ${PAYMENT_METHOD_LABEL[o.paymentMethod] ?? o.paymentMethod}`}
        actions={
          <>
            <StatusBadge value={o.status} map={ORDER_STATUS} className="h-7 px-3" />
            <StatusBadge value={o.paymentStatus} map={PAYMENT_STATUS} className="h-7 px-3" />
            {operates && anyCancellable && (
              <ReasonDialog trigger={<Button variant="destructive" size="sm"><XCircle /> Cancel order</Button>} title="Cancel every part not yet shipped?"
                description="Parts already on the way are not affected." confirmLabel="Cancel order" destructive
                isPending={cancel.isPending} onSubmit={(reason) => cancel.mutateAsync({ reason })} />
            )}
          </>
        }
      />
      {o.cancelReason && <p className="rounded-xl border bg-card px-4 py-3 text-sm"><span className="font-medium">Cancelled: </span>{o.cancelReason}</p>}
      <div className="grid gap-4 lg:grid-cols-[minmax(0,2fr)_minmax(0,1fr)] lg:gap-6">
        <div className="grid content-start gap-4">
          {o.vendorOrders.map((p) => <VendorOrderCard key={p.id} part={p} actions={partActions(p)} />)}
        </div>
        <div className="grid content-start gap-4">
          <section className="rounded-2xl border bg-card p-5 shadow-sm">
            <h2 className="mb-2 text-sm font-medium text-muted-foreground">Money</h2>
            <OrderMoney order={o} />
            {o.paymentDueAt && o.balanceDue > 0 && <p className="mt-2 text-xs text-muted-foreground">Payment due by {formatDateTime(o.paymentDueAt)}</p>}
          </section>
          {finance && <OrderPaymentsCard order={o} />}
          <section className="rounded-2xl border bg-card p-5 shadow-sm">
            <h2 className="mb-2 text-sm font-medium text-muted-foreground">Deliver to</h2>
            <ShippingAddressBlock address={o.shippingAddress} />
          </section>
          <section className="rounded-2xl border bg-card p-5 shadow-sm">
            <h2 className="mb-2 text-sm font-medium text-muted-foreground">History</h2>
            <ol className="space-y-2 text-sm">
              {[...o.history].reverse().map((h, i) => (
                <li key={`${h.at}-${i}`}>
                  <p>{h.vendorOrderNumber ? `${h.vendorOrderNumber}: ` : ""}{h.toStatus.replace(/_/g, " ").toLowerCase()}</p>
                  <p className="text-xs text-muted-foreground">{formatDateTime(h.at)}{h.actor ? ` · ${h.actor}` : ""}{h.reason ? ` · ${h.reason}` : ""}</p>
                </li>
              ))}
            </ol>
          </section>
        </div>
      </div>
    </>
  );
}
