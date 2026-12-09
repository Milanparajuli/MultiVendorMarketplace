"use client";

import type { ColumnDef } from "@tanstack/react-table";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { DataTable } from "@/components/shared/data-table";
import { ORDER_STATUS, PAYMENT_METHOD_LABEL, PAYMENT_STATUS } from "@/components/shared/order-status";
import { SearchInput } from "@/components/shared/search-input";
import { StatusBadge } from "@/components/shared/status-badge";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { privateRoutePath } from "@/config/route-paths";
import { useDebounce } from "@/hooks/use-debounce";
import { formatCurrency, formatDateTime } from "@/lib/utils";
import { ORDER_NUMBER, PAYMENT_FILTER, STATUS_FILTER } from "../_constants/order.constants";
import type { AdminOrderRow } from "../_schema/order.schema";
import { useAdminOrders } from "../_service/order.query";

const columns: ColumnDef<AdminOrderRow, unknown>[] = [
  {
    header: "Order",
    cell: ({ row }) => (
      <div>
        <p className="font-medium">{row.original.orderNumber}</p>
        <p className="text-xs text-muted-foreground">{row.original.storeCount} store{row.original.storeCount === 1 ? "" : "s"} · {PAYMENT_METHOD_LABEL[row.original.paymentMethod] ?? row.original.paymentMethod}</p>
      </div>
    ),
  },
  { header: "Status", cell: ({ row }) => <StatusBadge value={row.original.status} map={ORDER_STATUS} /> },
  { header: "Payment", cell: ({ row }) => <StatusBadge value={row.original.paymentStatus} map={PAYMENT_STATUS} /> },
  { header: "Total", cell: ({ row }) => <span className="tabular-nums">{formatCurrency(row.original.totalPayable)}</span> },
  { header: "Placed", cell: ({ row }) => <span className="whitespace-nowrap text-muted-foreground">{formatDateTime(row.original.placedAt)}</span> },
];

function Filter({ value, onChange, options, label }: { value: string; onChange: (v: string) => void; options: { value: string; label: string }[]; label: string }) {
  return (
    <Select value={value} onValueChange={onChange}>
      <SelectTrigger className="h-9 w-full bg-card sm:w-44" aria-label={label}><SelectValue /></SelectTrigger>
      <SelectContent>{options.map((o) => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}</SelectContent>
    </Select>
  );
}

export function OrdersView() {
  const router = useRouter();
  const [status, setStatus] = useState("ALL");
  const [payment, setPayment] = useState("ALL");
  const [search, setSearch] = useState("");
  const [page, setPage] = useState(0);
  const number = useDebounce(search.trim().toUpperCase());
  const orders = useAdminOrders({
    status: status === "ALL" ? undefined : status,
    paymentStatus: payment === "ALL" ? undefined : payment,
    orderNumber: ORDER_NUMBER.test(number) ? number : undefined,
    page,
    size: 20,
  });
  const reset = <T,>(set: (v: T) => void) => (v: T) => { set(v); setPage(0); };
  return (
    <>
      <PageHeader title="Orders" description="Every order on the marketplace, newest first. Open one to follow each store's part." />
      <div className="flex flex-col gap-2 sm:flex-row">
        <SearchInput value={search} onChange={reset(setSearch)} placeholder="Order number, e.g. HB-000123" />
        <Filter value={status} onChange={reset(setStatus)} options={STATUS_FILTER} label="Order status" />
        <Filter value={payment} onChange={reset(setPayment)} options={PAYMENT_FILTER} label="Payment status" />
      </div>
      <DataTable
        columns={columns}
        data={orders.data?.content ?? []}
        isLoading={orders.isLoading}
        page={orders.data}
        onPageChange={setPage}
        onRowClick={(o) => router.push(privateRoutePath.admin.order(o.id))}
        emptyTitle="No orders match"
      />
    </>
  );
}
