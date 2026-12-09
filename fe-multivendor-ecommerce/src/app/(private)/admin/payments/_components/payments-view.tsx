"use client";

import type { ColumnDef } from "@tanstack/react-table";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { DataTable } from "@/components/shared/data-table";
import { StatusBadge } from "@/components/shared/status-badge";
import { Badge } from "@/components/ui/badge";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Switch } from "@/components/ui/switch";
import { privateRoutePath } from "@/config/route-paths";
import { formatCurrency, formatDateTime } from "@/lib/utils";
import { LoadMore } from "../../_components/payments/load-more";
import { PaymentsTabs } from "../../_components/payments/payments-tabs";
import { ONLINE_STATUS } from "../../_constants/payment.constants";
import type { PaymentRow } from "../../_schema/payment.schema";
import { usePayments } from "../../_service/payment.query";

const columns: ColumnDef<PaymentRow, unknown>[] = [
  {
    header: "Order",
    cell: ({ row }) => (
      <div>
        <p className="font-medium">{row.original.orderNumber}</p>
        <p className="text-xs text-muted-foreground">{row.original.provider}{row.original.providerTxnId ? ` · ${row.original.providerTxnId}` : ""}</p>
      </div>
    ),
  },
  {
    header: "Status",
    cell: ({ row }) => (
      <div className="flex flex-wrap gap-1">
        <StatusBadge value={row.original.status} map={ONLINE_STATUS} />
        {row.original.needsReview && <Badge variant="destructive">Review</Badge>}
      </div>
    ),
  },
  { header: "Amount", cell: ({ row }) => <span className="tabular-nums">{formatCurrency(row.original.amount)}</span> },
  { header: "Started", cell: ({ row }) => <span className="whitespace-nowrap text-muted-foreground">{formatDateTime(row.original.createdAt)}</span> },
];

const STATUSES = [{ value: "ALL", label: "Any status" }, ...Object.entries(ONLINE_STATUS).map(([value, s]) => ({ value, label: s.label }))];

export function PaymentsView() {
  const router = useRouter();
  const [status, setStatus] = useState("ALL");
  const [review, setReview] = useState(false);
  const list = usePayments({ status: status === "ALL" ? undefined : status, needsReview: review || undefined });
  return (
    <>
      <PageHeader title="Payments" description="eSewa and Khalti payments. Flagged ones need a person to look at them." />
      <PaymentsTabs />
      <div className="flex flex-col gap-3 sm:flex-row sm:items-center">
        <Select value={status} onValueChange={setStatus}>
          <SelectTrigger className="h-9 w-full bg-card sm:w-44" aria-label="Payment status"><SelectValue /></SelectTrigger>
          <SelectContent>{STATUSES.map((o) => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}</SelectContent>
        </Select>
        <label className="flex items-center gap-2 text-sm"><Switch checked={review} onCheckedChange={setReview} /> Only flagged for review</label>
      </div>
      <DataTable
        columns={columns}
        data={list.data?.pages.flatMap((p) => p.content) ?? []}
        isLoading={list.isLoading}
        onRowClick={(p) => router.push(privateRoutePath.admin.payment(p.id))}
        emptyTitle={review ? "Nothing to review" : "No payments yet"}
      />
      <LoadMore hasNextPage={list.hasNextPage} isFetchingNextPage={list.isFetchingNextPage} fetchNextPage={list.fetchNextPage} />
    </>
  );
}
