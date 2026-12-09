"use client";

import { ArrowLeft, RefreshCw } from "lucide-react";
import Link from "next/link";
import { PageHeader } from "@/components/layout/page-header";
import { ErrorState } from "@/components/shared/error-state";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { ReasonDialog } from "@/components/shared/reason-dialog";
import { StatusBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { privateRoutePath } from "@/config/route-paths";
import { formatCurrency, formatDateTime } from "@/lib/utils";
import { ONLINE_STATUS } from "../../_constants/payment.constants";
import { paymentAPI } from "../../_service/payment.api";
import { usePayment, usePaymentMutation } from "../../_service/payment.query";

function Row({ label, value }: { label: string; value: React.ReactNode }) {
  return (
    <div className="flex justify-between gap-4 py-1.5 text-sm">
      <dt className="text-muted-foreground">{label}</dt>
      <dd className="text-right break-all">{value ?? "—"}</dd>
    </div>
  );
}

export function PaymentDetailView({ paymentId }: { paymentId: string }) {
  const detail = usePayment(paymentId);
  const recheck = usePaymentMutation(paymentAPI.recheck, () => ({ pathParams: { paymentId } }));
  const reviewed = usePaymentMutation(paymentAPI.reviewed, (note: string) => ({ pathParams: { paymentId }, body: { note } }));
  if (detail.isLoading) return <PageSkeleton />;
  if (!detail.data) return <ErrorState onRetry={() => void detail.refetch()} />;
  const d = detail.data;
  const p = d.payment;
  return (
    <>
      <Button variant="ghost" size="sm" className="-ml-2 self-start" asChild>
        <Link href={privateRoutePath.admin.payments}><ArrowLeft /> Payments</Link>
      </Button>
      <PageHeader
        title={`${p.provider} · ${formatCurrency(p.amount)}`}
        description={`For order ${p.orderNumber}, started ${formatDateTime(p.createdAt)}`}
        actions={
          <>
            <StatusBadge value={p.status} map={ONLINE_STATUS} className="h-7 px-3" />
            <Button variant="outline" size="sm" disabled={recheck.isPending} onClick={() => recheck.mutate(undefined)}>
              <RefreshCw className={recheck.isPending ? "animate-spin" : undefined} /> Ask {p.provider} again
            </Button>
          </>
        }
      />
      {d.needsReview && (
        <div className="flex flex-col gap-3 rounded-xl border border-destructive/40 bg-destructive/5 p-4 sm:flex-row sm:items-center sm:justify-between">
          <div>
            <p className="font-medium">Needs review</p>
            <p className="text-sm text-muted-foreground">{d.reviewReason ?? "The provider's answer was unclear."}</p>
          </div>
          <ReasonDialog trigger={<Button size="sm">Mark reviewed</Button>} title="Close the review" description="Say what you checked or did; it stays in the payment's history."
            confirmLabel="Mark reviewed" label="What was done" maxLength={300} isPending={reviewed.isPending} onSubmit={(note) => reviewed.mutateAsync(note)} />
        </div>
      )}
      <div className="grid gap-4 lg:grid-cols-2">
        <section className="rounded-2xl border bg-card p-5 shadow-sm">
          <dl className="divide-y">
            <Row label="Order" value={<Link className="text-primary hover:underline" href={privateRoutePath.admin.order(p.orderId)}>{p.orderNumber}</Link>} />
            <Row label="Paid" value={p.paidAmount !== null ? formatCurrency(p.paidAmount) : null} />
            <Row label="Paid at" value={p.paidAt ? formatDateTime(p.paidAt) : null} />
            <Row label="Provider's transaction" value={p.providerTransactionId} />
            <Row label="Provider's status" value={d.providerStatus} />
            <Row label="Checks" value={`${d.checks}${d.lastCheckedAt ? `, last ${formatDateTime(d.lastCheckedAt)}` : ""}`} />
            {d.nextCheckAt && <Row label="Next check" value={formatDateTime(d.nextCheckAt)} />}
            {p.expiresAt && <Row label="Expires" value={formatDateTime(p.expiresAt)} />}
          </dl>
        </section>
        <section className="rounded-2xl border bg-card p-5 shadow-sm">
          <h2 className="mb-2 text-sm font-medium text-muted-foreground">History</h2>
          <ol className="space-y-2 text-sm">
            {[...d.history].reverse().map((h, i) => (
              <li key={`${h.occurredAt}-${i}`}>
                <p>{ONLINE_STATUS[h.toStatus]?.label ?? h.toStatus}{h.providerStatus ? ` (${h.providerStatus})` : ""}</p>
                <p className="text-xs text-muted-foreground">{formatDateTime(h.occurredAt)} · {h.source.toLowerCase()}{h.note ? ` · ${h.note}` : ""}</p>
              </li>
            ))}
          </ol>
        </section>
      </div>
    </>
  );
}
