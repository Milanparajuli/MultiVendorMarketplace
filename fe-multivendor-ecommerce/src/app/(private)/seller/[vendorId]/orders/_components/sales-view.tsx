"use client";

import type { ColumnDef } from "@tanstack/react-table";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { DataTable } from "@/components/shared/data-table";
import { PAYMENT_METHOD_LABEL, VENDOR_ORDER_STATUS } from "@/components/shared/order-status";
import { StatusBadge } from "@/components/shared/status-badge";
import { Badge } from "@/components/ui/badge";
import { Tabs, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { privateRoutePath } from "@/config/route-paths";
import { formatCurrency, formatDateTime } from "@/lib/utils";
import type { SaleRow } from "../_schema/sale.schema";
import { useSales } from "../_service/sale.query";

const TABS = [
  { value: "AWAITING_ACCEPTANCE", label: "To accept" },
  { value: "ACCEPTED", label: "To ship" },
  { value: "DISPATCHED", label: "On the way" },
  { value: "DELIVERED", label: "Delivered" },
  { value: "ALL", label: "All" },
];

const columns: ColumnDef<SaleRow, unknown>[] = [
  {
    header: "Order",
    cell: ({ row }) => (
      <div>
        <p className="font-medium">{row.original.orderNumber}</p>
        <p className="text-xs text-muted-foreground">{row.original.itemCount} item{row.original.itemCount === 1 ? "" : "s"} · {PAYMENT_METHOD_LABEL[row.original.paymentMethod] ?? row.original.paymentMethod}</p>
      </div>
    ),
  },
  {
    header: "Status",
    cell: ({ row }) => (
      <div className="flex flex-wrap gap-1">
        <StatusBadge value={row.original.status} map={VENDOR_ORDER_STATUS} />
        {row.original.status === "ACCEPTED" && !row.original.readyToShip && <Badge variant="outline">Waiting for payment</Badge>}
      </div>
    ),
  },
  { header: "You receive", cell: ({ row }) => <span className="tabular-nums">{formatCurrency(row.original.netAmount)}</span> },
  {
    header: "Placed",
    cell: ({ row }) => (
      <div className="text-sm">
        <p className="whitespace-nowrap text-muted-foreground">{formatDateTime(row.original.placedAt)}</p>
        {row.original.status === "AWAITING_ACCEPTANCE" && row.original.acceptanceDueAt && <p className="text-xs text-amber-700 dark:text-amber-400">Accept by {formatDateTime(row.original.acceptanceDueAt)}</p>}
      </div>
    ),
  },
];

export function SalesView({ vendorId }: { vendorId: string }) {
  const router = useRouter();
  const [tab, setTab] = useState("AWAITING_ACCEPTANCE");
  const [page, setPage] = useState(0);
  const sales = useSales(vendorId, { status: tab === "ALL" ? undefined : tab, page, size: 20 });
  return (
    <>
      <PageHeader title="Orders" description="Accept new orders before their deadline, then pack and hand them to the courier." />
      <Tabs value={tab} onValueChange={(v) => { setTab(v); setPage(0); }}>
        <TabsList className="flex-wrap">{TABS.map((t) => <TabsTrigger key={t.value} value={t.value}>{t.label}</TabsTrigger>)}</TabsList>
      </Tabs>
      <DataTable columns={columns} data={sales.data?.content ?? []} isLoading={sales.isLoading} page={sales.data} onPageChange={setPage}
        onRowClick={(s) => router.push(privateRoutePath.seller.order(vendorId, s.id))} emptyTitle="No orders here" />
    </>
  );
}
