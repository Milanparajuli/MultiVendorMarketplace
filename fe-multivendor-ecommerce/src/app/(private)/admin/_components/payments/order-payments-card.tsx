"use client";

import Link from "next/link";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { ReasonDialog } from "@/components/shared/reason-dialog";
import { StatusBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { privateRoutePath } from "@/config/route-paths";
import type { OrderView } from "@/lib/orders/order.types";
import { formatCurrency, formatDateTime } from "@/lib/utils";
import { MANUAL_METHOD_LABEL, MANUAL_STATUS, ONLINE_STATUS, REFUND_STATUS } from "../../_constants/payment.constants";
import { paymentAPI } from "../../_service/payment.api";
import { useManualPayments, usePaymentMutation, usePayments, useRefunds } from "../../_service/payment.query";
import { ManualActions } from "./manual-actions";
import { RecordPaymentDialog } from "./record-payment-dialog";
import { RefundDialog, type RefundSource } from "./refund-dialog";

/** Finance's view of one order: every payment, every refund, and the actions on them. */
export function OrderPaymentsCard({ order }: { order: OrderView }) {
  const online = usePayments({ orderId: order.id });
  const manual = useManualPayments({ orderId: order.id });
  const refunds = useRefunds(order.id, true);
  const approve = usePaymentMutation(paymentAPI.approveRefund, (refundId: string) => ({ pathParams: { refundId }, body: { note: null } }));
  const reject = usePaymentMutation(paymentAPI.rejectRefund, (v: { refundId: string; note: string }) => ({ pathParams: { refundId: v.refundId }, body: { note: v.note } }));

  const onlineRows = online.data?.pages.flatMap((p) => p.content) ?? [];
  const manualRows = manual.data?.pages.flatMap((p) => p.content) ?? [];
  const sources: RefundSource[] = [
    ...onlineRows.filter((p) => p.status === "PAID").map((p) => ({ id: p.id, label: `${p.provider} · ${formatCurrency(p.paidAmount ?? p.amount)}` })),
    ...manualRows.filter((m) => m.status === "VERIFIED").map((m) => ({ id: m.id, label: `${MANUAL_METHOD_LABEL[m.method]} · ${formatCurrency(m.verifiedAmount ?? m.claimedAmount)}` })),
  ];
  const loading = online.isLoading || manual.isLoading || refunds.isLoading;

  return (
    <section className="space-y-4 rounded-2xl border bg-card p-5 shadow-sm">
      <header className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-sm font-medium text-muted-foreground">Payments and refunds</h2>
        <div className="flex gap-1">
          {order.balanceDue > 0 && <RecordPaymentDialog orderId={order.id} orderNumber={order.orderNumber} balanceDue={order.balanceDue} />}
          <RefundDialog sources={sources} refundDue={order.refundDue} />
        </div>
      </header>
      {loading && <Skeleton className="h-20" />}
      {!loading && onlineRows.length + manualRows.length === 0 && <p className="text-sm text-muted-foreground">No payments yet.</p>}
      <ul className="divide-y text-sm">
        {onlineRows.map((p) => (
          <li key={p.id} className="flex items-center justify-between gap-2 py-2">
            <Link href={privateRoutePath.admin.payment(p.id)} className="min-w-0 hover:text-primary">
              <p className="font-medium">{p.provider} · {formatCurrency(p.amount)}</p>
              <p className="text-xs text-muted-foreground">{formatDateTime(p.createdAt)}{p.needsReview ? " · needs review" : ""}</p>
            </Link>
            <StatusBadge value={p.status} map={ONLINE_STATUS} />
          </li>
        ))}
        {manualRows.map((m) => (
          <li key={m.id} className="space-y-2 py-2">
            <div className="flex items-center justify-between gap-2">
              <div className="min-w-0">
                <p className="font-medium">{MANUAL_METHOD_LABEL[m.method]} · {formatCurrency(m.verifiedAmount ?? m.claimedAmount)}</p>
                <p className="text-xs text-muted-foreground">Ref {m.reference} · {formatDateTime(m.paidAt)}{m.recordedByStaff ? " · recorded by staff" : ""}</p>
              </div>
              <StatusBadge value={m.status} map={MANUAL_STATUS} />
            </div>
            <ManualActions payment={m} />
          </li>
        ))}
      </ul>
      {(refunds.data?.length ?? 0) > 0 && (
        <div className="space-y-2 border-t pt-3">
          <h3 className="text-xs font-medium tracking-wide text-muted-foreground uppercase">Refunds</h3>
          <ul className="divide-y text-sm">
            {refunds.data?.map((r) => (
              <li key={r.id} className="space-y-2 py-2">
                <div className="flex items-center justify-between gap-2">
                  <div className="min-w-0">
                    <p className="font-medium">{formatCurrency(r.amount)} · ref {r.providerReference}</p>
                    <p className="text-xs text-muted-foreground">{r.reason}{r.decisionNote ? ` · ${r.decisionNote}` : ""}</p>
                  </div>
                  <StatusBadge value={r.status} map={REFUND_STATUS} />
                </div>
                {r.status === "REQUESTED" && (
                  <div className="flex justify-end gap-1">
                    <ReasonDialog trigger={<Button variant="ghost" size="sm">Reject</Button>} title="Reject this refund?" description="Nothing changes on the order."
                      confirmLabel="Reject" destructive minLength={1} maxLength={300} label="Note" isPending={reject.isPending}
                      onSubmit={(note) => reject.mutateAsync({ refundId: r.id, note })} />
                    <ConfirmDialog trigger={<Button size="sm">Approve</Button>} title="Approve this refund?"
                      description="Someone other than whoever recorded it must approve it. The order's balance changes now."
                      confirmLabel="Approve" onConfirm={() => approve.mutate(r.id)} />
                  </div>
                )}
              </li>
            ))}
          </ul>
        </div>
      )}
    </section>
  );
}
