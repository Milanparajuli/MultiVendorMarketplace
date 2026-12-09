"use client";

import type { ColumnDef } from "@tanstack/react-table";
import { Pencil, Plus } from "lucide-react";
import { useMemo, useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { DataTable } from "@/components/shared/data-table";
import { StatusBadge, type StatusStyle } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { formatBps, formatCurrency, formatDate, formatNumber } from "@/lib/utils";
import type { Coupon } from "../_schema/coupon.schema";
import { useCoupons } from "../_service/coupon.query";
import { CouponDialog } from "./coupon-dialog";

const STATE: Record<string, StatusStyle> = {
  live: { label: "Live", tone: "success" },
  scheduled: { label: "Scheduled", tone: "info" },
  expired: { label: "Expired", tone: "neutral" },
  off: { label: "Off", tone: "neutral" },
  used: { label: "Used up", tone: "warning" },
};

function stateOf(c: Coupon): string {
  const now = Date.now();
  if (!c.active) return "off";
  if (c.usageLimit !== null && c.usedCount >= c.usageLimit) return "used";
  if (new Date(c.endsAt).getTime() <= now) return "expired";
  return new Date(c.startsAt).getTime() > now ? "scheduled" : "live";
}

export function CouponsView() {
  const coupons = useCoupons();
  const [editing, setEditing] = useState<Coupon | "new" | null>(null);
  const columns = useMemo<ColumnDef<Coupon, unknown>[]>(() => [
    {
      header: "Code",
      cell: ({ row }) => (
        <div>
          <p className="font-mono font-medium">{row.original.code}</p>
          {row.original.description && <p className="text-xs text-muted-foreground">{row.original.description}</p>}
        </div>
      ),
    },
    {
      header: "Discount",
      cell: ({ row }) => {
        const c = row.original;
        return c.discountType === "PERCENT"
          ? `${formatBps(c.discountValue)} off${c.maxDiscount ? `, up to ${formatCurrency(c.maxDiscount)}` : ""}`
          : `${formatCurrency(c.discountValue)} off`;
      },
    },
    { header: "State", cell: ({ row }) => <StatusBadge value={stateOf(row.original)} map={STATE} /> },
    { header: "Used", cell: ({ row }) => `${formatNumber(row.original.usedCount)}${row.original.usageLimit ? ` / ${formatNumber(row.original.usageLimit)}` : ""}` },
    { header: "Valid", cell: ({ row }) => <span className="text-xs whitespace-nowrap text-muted-foreground">{formatDate(row.original.startsAt)} – {formatDate(row.original.endsAt)}</span> },
    { id: "edit", header: "", cell: ({ row }) => <Button variant="ghost" size="icon-sm" aria-label={`Edit ${row.original.code}`} onClick={() => setEditing(row.original)}><Pencil /></Button> },
  ], []);
  return (
    <>
      <PageHeader title="Coupons" description="Discount codes customers use at checkout." actions={<Button onClick={() => setEditing("new")}><Plus /> New coupon</Button>} />
      <DataTable columns={columns} data={coupons.data ?? []} isLoading={coupons.isLoading} emptyTitle="No coupons yet" emptyDescription="Create one for a festival or a launch." />
      {editing && <CouponDialog coupon={editing === "new" ? undefined : editing} onClose={() => setEditing(null)} />}
    </>
  );
}
