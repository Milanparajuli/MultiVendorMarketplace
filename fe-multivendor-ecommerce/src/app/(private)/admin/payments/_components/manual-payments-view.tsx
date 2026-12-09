"use client";

import type { ColumnDef } from "@tanstack/react-table";
import Link from "next/link";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { DataTable } from "@/components/shared/data-table";
import { StatusBadge } from "@/components/shared/status-badge";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { privateRoutePath } from "@/config/route-paths";
import { formatCurrency, formatDateTime } from "@/lib/utils";
import { LoadMore } from "../../_components/payments/load-more";
import { ManualActions } from "../../_components/payments/manual-actions";
import { PaymentsTabs } from "../../_components/payments/payments-tabs";
import { MANUAL_METHOD_LABEL, MANUAL_STATUS } from "../../_constants/payment.constants";
import type { ManualPayment } from "../../_schema/payment.schema";
import { useManualPayments } from "../../_service/payment.query";

const columns: ColumnDef<ManualPayment, unknown>[] = [
  {
    header: "Order",
    cell: ({ row }) => (
      <div>
        <Link href={privateRoutePath.admin.order(row.original.orderId)} className="font-medium hover:text-primary">{row.original.orderNumber}</Link>
        <p className="text-xs text-muted-foreground">{MANUAL_METHOD_LABEL[row.original.method]}{row.original.recordedByStaff ? " · recorded by staff" : ""}</p>
      </div>
    ),
  },
  {
    header: "Reported",
    cell: ({ row }) => (
      <div>
        <p className="tabular-nums">{formatCurrency(row.original.claimedAmount)}</p>
        <p className="text-xs text-muted-foreground">Ref {row.original.reference}{row.original.payerName ? ` · ${row.original.payerName}` : ""}</p>
      </div>
    ),
  },
  {
    header: "Proof",
    cell: ({ row }) => row.original.proofUrl
      ? <a href={row.original.proofUrl} target="_blank" rel="noopener noreferrer nofollow" className="text-primary hover:underline">Open</a>
      : <span className="text-muted-foreground">—</span>,
  },
  { header: "Paid at", cell: ({ row }) => <span className="whitespace-nowrap text-muted-foreground">{formatDateTime(row.original.paidAt)}</span> },
  { header: "Status", cell: ({ row }) => <StatusBadge value={row.original.status} map={MANUAL_STATUS} /> },
  { id: "actions", header: "", cell: ({ row }) => <ManualActions payment={row.original} /> },
];

const STATUSES = [{ value: "SUBMITTED", label: "To check" }, { value: "VERIFIED", label: "Verified" }, { value: "REJECTED", label: "Rejected" }, { value: "ALL", label: "All" }];
const METHODS = [{ value: "ALL", label: "Any method" }, ...Object.entries(MANUAL_METHOD_LABEL).map(([value, label]) => ({ value, label }))];

export function ManualPaymentsView() {
  const [status, setStatus] = useState("SUBMITTED");
  const [method, setMethod] = useState("ALL");
  const list = useManualPayments({ status: status === "ALL" ? undefined : status, method: method === "ALL" ? undefined : method });
  return (
    <>
      <PageHeader title="Payments" description="Bank transfers, QR payments and cash. Check each against your statement before crediting it." />
      <PaymentsTabs />
      <div className="flex flex-col gap-2 sm:flex-row">
        <Select value={status} onValueChange={setStatus}>
          <SelectTrigger className="h-9 w-full bg-card sm:w-44" aria-label="Status"><SelectValue /></SelectTrigger>
          <SelectContent>{STATUSES.map((o) => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}</SelectContent>
        </Select>
        <Select value={method} onValueChange={setMethod}>
          <SelectTrigger className="h-9 w-full bg-card sm:w-44" aria-label="Method"><SelectValue /></SelectTrigger>
          <SelectContent>{METHODS.map((o) => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}</SelectContent>
        </Select>
      </div>
      <DataTable columns={columns} data={list.data?.pages.flatMap((p) => p.content) ?? []} isLoading={list.isLoading}
        emptyTitle={status === "SUBMITTED" ? "Nothing waiting to be checked" : "No payments match"} />
      <LoadMore hasNextPage={list.hasNextPage} isFetchingNextPage={list.isFetchingNextPage} fetchNextPage={list.fetchNextPage} />
    </>
  );
}
