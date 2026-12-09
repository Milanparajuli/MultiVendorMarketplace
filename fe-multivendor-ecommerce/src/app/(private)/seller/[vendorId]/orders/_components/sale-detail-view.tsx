"use client";

import { ArrowLeft, Check, Truck, X } from "lucide-react";
import Link from "next/link";
import { PageHeader } from "@/components/layout/page-header";
import { VendorOrderCard } from "@/components/orders/vendor-order-card";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { ErrorState } from "@/components/shared/error-state";
import { PAYMENT_METHOD_LABEL } from "@/components/shared/order-status";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { ReasonDialog } from "@/components/shared/reason-dialog";
import { Button } from "@/components/ui/button";
import { privateRoutePath } from "@/config/route-paths";
import { formatBps, formatCurrency, formatDateTime } from "@/lib/utils";
import { saleAPI } from "../_service/sale.api";
import { useSale, useSaleAction } from "../_service/sale.query";

export function SaleDetailView({ vendorId, vendorOrderId }: { vendorId: string; vendorOrderId: string }) {
  const sale = useSale(vendorId, vendorOrderId);
  const accept = useSaleAction(vendorId, vendorOrderId, saleAPI.accept);
  const reject = useSaleAction(vendorId, vendorOrderId, saleAPI.reject, (reason: string) => ({ reason }));
  const dispatch = useSaleAction(vendorId, vendorOrderId, saleAPI.dispatch);
  if (sale.isLoading) return <PageSkeleton />;
  if (!sale.data) return <ErrorState onRetry={() => void sale.refetch()} />;
  const s = sale.data;
  const commission = s.items.reduce((sum, i) => sum + (i.netAmount * i.commissionRateBps) / 10_000, 0);

  const actions = (
    <>
      {s.status === "AWAITING_ACCEPTANCE" && (
        <>
          <ReasonDialog trigger={<Button size="sm" variant="ghost"><X /> Decline</Button>} title="Decline this order?"
            description="The customer is told, and anything they paid for this part is due back to them." confirmLabel="Decline" destructive
            isPending={reject.isPending} onSubmit={(reason) => reject.mutateAsync(reason)} />
          <Button size="sm" disabled={accept.isPending} onClick={() => accept.mutate(undefined)}><Check /> Accept</Button>
        </>
      )}
      {s.status === "ACCEPTED" && (
        s.readyToShip
          ? <ConfirmDialog trigger={<Button size="sm"><Truck /> Hand to courier</Button>} title="Handed to the courier?" description="The customer is told it is on the way." confirmLabel="Dispatched" onConfirm={() => dispatch.mutate(undefined)} />
          : <p className="text-sm text-muted-foreground">Ship once the customer&apos;s payment is confirmed.</p>
      )}
    </>
  );

  return (
    <>
      <Button variant="ghost" size="sm" className="-ml-2 self-start" asChild>
        <Link href={privateRoutePath.seller.orders(vendorId)}><ArrowLeft /> Orders</Link>
      </Button>
      <PageHeader
        title={s.orderNumber}
        description={`Placed ${formatDateTime(s.placedAt)} · ${PAYMENT_METHOD_LABEL[s.paymentMethod] ?? s.paymentMethod}${s.status === "AWAITING_ACCEPTANCE" && s.acceptanceDueAt ? ` · accept by ${formatDateTime(s.acceptanceDueAt)}` : ""}`}
      />
      <div className="grid gap-4 lg:grid-cols-[minmax(0,2fr)_minmax(0,1fr)] lg:gap-6">
        <VendorOrderCard
          part={{ ...s, vendorId, vendorName: "Items", deliveryAttempts: 0, cancelledAt: null }}
          actions={<div className="flex flex-wrap items-center gap-2">{actions}</div>}
        />
        <section className="h-fit rounded-2xl border bg-card p-5 shadow-sm">
          <h2 className="mb-2 text-sm font-medium text-muted-foreground">Your earnings</h2>
          <dl className="space-y-1 text-sm">
            <div className="flex justify-between"><dt>Goods</dt><dd className="tabular-nums">{formatCurrency(s.goodsSubtotal)}</dd></div>
            {s.discountTotal > 0 && <div className="flex justify-between"><dt>Coupon share</dt><dd className="tabular-nums">− {formatCurrency(s.discountTotal)}</dd></div>}
            <div className="flex justify-between text-muted-foreground"><dt>Commission (estimate)</dt><dd className="tabular-nums">− {formatCurrency(Math.round(commission * 100) / 100)}</dd></div>
          </dl>
          <ul className="mt-3 space-y-1 border-t pt-3 text-xs text-muted-foreground">
            {s.items.map((i) => <li key={i.variantId}>{i.sku}: {formatBps(i.commissionRateBps)} commission, returns within {i.returnWindowDays} days</li>)}
          </ul>
        </section>
      </div>
    </>
  );
}
