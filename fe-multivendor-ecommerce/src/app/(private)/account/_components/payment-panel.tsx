"use client";

import { Banknote, Loader2 } from "lucide-react";
import { StatusBadge, type StatusStyle } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { privateRoutePath } from "@/config/route-paths";
import type { OrderView } from "@/lib/orders/order.types";
import { usePayInstructions } from "@/lib/payments/customer-payment.query";
import { formatCurrency, formatDateTime } from "@/lib/utils";
import { useIdempotencyKey } from "@/hooks/use-idempotency-key";
import { useOrderPayments, usePaymentReports, useStartPayment } from "../_service/customer-payment.query";
import { ReportPaymentDialog } from "./report-payment-dialog";

const REPORT: Record<string, StatusStyle> = {
  SUBMITTED: { label: "Being checked", tone: "warning" },
  VERIFIED: { label: "Received", tone: "success" },
  REJECTED: { label: "Not found", tone: "danger" },
};
const ONLINE: Record<string, StatusStyle> = {
  INITIATED: { label: "Started", tone: "neutral" },
  PENDING: { label: "Confirming", tone: "info" },
  PAID: { label: "Paid", tone: "success" },
  FAILED: { label: "Failed", tone: "danger" },
  EXPIRED: { label: "Expired", tone: "neutral" },
  CANCELLED: { label: "Cancelled", tone: "neutral" },
  SUPERSEDED: { label: "Replaced", tone: "neutral" },
};

function Instructions({ method }: { method: "BANK_TRANSFER" | "QR" }) {
  const instructions = usePayInstructions();
  const i = instructions.data?.find((x) => x.method === method);
  if (!i) return null;
  return (
    <div className="space-y-2 rounded-xl bg-muted/60 p-4 text-sm">
      {method === "BANK_TRANSFER" ? (
        <dl className="grid gap-1 sm:grid-cols-[auto_1fr] sm:gap-x-4">
          <dt className="text-muted-foreground">Account name</dt><dd className="font-medium">{i.accountName}</dd>
          <dt className="text-muted-foreground">Bank</dt><dd>{i.bankName}{i.branch ? `, ${i.branch}` : ""}</dd>
          <dt className="text-muted-foreground">Account number</dt><dd className="font-mono font-medium">{i.accountNumber}</dd>
        </dl>
      ) : (
        <div className="flex flex-col items-center gap-2 sm:flex-row sm:items-start">
          {/* eslint-disable-next-line @next/next/no-img-element -- the marketplace's QR image on its own host */}
          {i.qrImageUrl && <img src={i.qrImageUrl} alt={`QR code to pay ${i.accountName}`} referrerPolicy="no-referrer" className="size-44 rounded-lg border bg-white object-contain p-2" />}
          <p>Scan with your banking or wallet app. Payee: <span className="font-medium">{i.accountName}</span></p>
        </div>
      )}
      {i.note && <p className="text-muted-foreground">{i.note}</p>}
    </div>
  );
}

/** How to pay what is still due, and what has been paid or reported so far. */
export function PaymentPanel({ order }: { order: OrderView }) {
  const online = order.paymentMethod === "ESEWA" || order.paymentMethod === "KHALTI";
  const manual = order.paymentMethod === "BANK_TRANSFER" || order.paymentMethod === "QR";
  const payments = useOrderPayments(order.id, online);
  const reports = usePaymentReports(order.id, manual);
  const start = useStartPayment();
  const [key] = useIdempotencyKey();
  const cancelled = order.status === "CANCELLED";
  const due = order.balanceDue > 0 && !cancelled;
  const confirming = payments.data?.some((p) => p.confirming);
  const waitingCheck = reports.data?.some((r) => r.status === "SUBMITTED");

  return (
    <section className="space-y-4 rounded-2xl border bg-card p-5 shadow-sm">
      <h2 className="flex items-center gap-2 font-medium"><Banknote className="size-4" /> Payment</h2>
      {order.paymentMethod === "CASH_ON_DELIVERY" && due && <p className="text-sm">Pay <span className="font-semibold">{formatCurrency(order.balanceDue)}</span> in cash to the courier when your parcel arrives.</p>}

      {online && due && (
        confirming
          ? <p className="flex items-center gap-2 text-sm"><Loader2 className="size-4 animate-spin" /> Confirming your payment with {order.paymentMethod === "ESEWA" ? "eSewa" : "Khalti"}…</p>
          : (
            <div className="space-y-2">
              <p className="text-sm">Pay <span className="font-semibold">{formatCurrency(order.balanceDue)}</span>{order.paymentDueAt ? ` by ${formatDateTime(order.paymentDueAt)}` : ""}, or the order is cancelled.</p>
              <Button disabled={start.isPending} onClick={() => {
                const provider = order.paymentMethod as "ESEWA" | "KHALTI";
                start.mutate({ key, orderId: order.id, provider, returnUrl: `${window.location.origin}${privateRoutePath.account.paymentReturn(provider === "ESEWA" ? "esewa" : "khalti")}` });
              }}>
                {start.isPending ? "Opening…" : `Pay with ${order.paymentMethod === "ESEWA" ? "eSewa" : "Khalti"}`}
              </Button>
            </div>
          )
      )}

      {manual && due && (
        <div className="space-y-3">
          <p className="text-sm">
            {waitingCheck ? "We are checking the payment you reported. " : `Send ${formatCurrency(order.balanceDue)}${order.paymentDueAt ? ` by ${formatDateTime(order.paymentDueAt)}` : ""}, then tell us. `}
            Use <span className="font-mono font-medium">{order.orderNumber}</span> as the remark.
          </p>
          <Instructions method={order.paymentMethod as "BANK_TRANSFER" | "QR"} />
          <ReportPaymentDialog orderId={order.id} method={order.paymentMethod as "BANK_TRANSFER" | "QR"} amount={order.balanceDue} />
        </div>
      )}

      {!due && !cancelled && order.verifiedPaid > 0 && <p className="text-sm text-emerald-700 dark:text-emerald-400">Paid in full. Thank you.</p>}
      {order.refundDue > 0 && <p className="text-sm">{formatCurrency(order.refundDue)} is due back to you; the marketplace returns it and it shows here when done.</p>}

      {(payments.data?.length ?? 0) + (reports.data?.length ?? 0) > 0 && (
        <ul className="divide-y border-t pt-2 text-sm">
          {payments.data?.map((p) => (
            <li key={p.id} className="flex items-center justify-between gap-2 py-2">
              <span>{p.provider === "ESEWA" ? "eSewa" : "Khalti"} · {formatCurrency(p.amount)} <span className="text-xs text-muted-foreground">{formatDateTime(p.createdAt)}</span></span>
              <StatusBadge value={p.status} map={ONLINE} />
            </li>
          ))}
          {reports.data?.map((r) => (
            <li key={r.id} className="space-y-1 py-2">
              <div className="flex items-center justify-between gap-2">
                <span>{formatCurrency(r.verifiedAmount ?? r.claimedAmount)} · ref {r.reference}</span>
                <StatusBadge value={r.status} map={REPORT} />
              </div>
              {r.decisionNote && <p className="text-xs text-muted-foreground">{r.decisionNote}</p>}
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
