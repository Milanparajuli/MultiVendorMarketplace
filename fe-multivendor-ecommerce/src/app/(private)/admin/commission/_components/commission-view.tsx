"use client";

import type { ColumnDef } from "@tanstack/react-table";
import { useMemo, useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { DataTable } from "@/components/shared/data-table";
import { StatusBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { Tabs, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { hasAnyRole } from "@/lib/auth/session-user";
import { formatBps, formatDateTime } from "@/lib/utils";
import { useAuth } from "@/providers/auth-context";
import { useCategories, useCommissionRange } from "../../_service/admin-shared.query";
import { RULE_STATE, SCOPE_OPTIONS } from "../_constants/commission.constants";
import type { CommissionRule, RuleState } from "../_schema/commission.schema";
import { useCommissionRules, useEndRule } from "../_service/commission.query";
import { RuleDialog } from "./rule-dialog";

const MARKETPLACE_LABEL = SCOPE_OPTIONS.find((o) => o.value === "MARKETPLACE")?.label ?? "Whole marketplace";

export function CommissionView() {
  const { user } = useAuth();
  const canEdit = hasAnyRole(user, "ADMIN");
  const [state, setState] = useState<RuleState | "ALL">("ACTIVE");
  const [page, setPage] = useState(0);
  const range = useCommissionRange(true);
  const categories = useCategories();
  const rules = useCommissionRules({ state: state === "ALL" ? undefined : state, page });
  const end = useEndRule();
  const categoryLabel = useMemo(() => new Map(categories.data?.map((c) => [c.id, c.label])), [categories.data]);

  const columns = useMemo<ColumnDef<CommissionRule, unknown>[]>(() => [
    {
      header: "Applies to",
      cell: ({ row }) => (
        <div>
          <p className="font-medium">
            {[row.original.vendorName, row.original.categoryId ? (categoryLabel.get(row.original.categoryId) ?? row.original.categoryPath) : null]
              .filter(Boolean).join(" · ") || MARKETPLACE_LABEL}
          </p>
          {row.original.note && <p className="text-xs text-muted-foreground">{row.original.note}</p>}
        </div>
      ),
    },
    { header: "Rate", cell: ({ row }) => <span className="font-medium tabular-nums">{formatBps(row.original.rateBps)}</span> },
    { header: "State", cell: ({ row }) => <StatusBadge value={row.original.state} map={RULE_STATE} /> },
    {
      header: "When",
      cell: ({ row }) => (
        <span className="text-xs whitespace-nowrap text-muted-foreground">
          {formatDateTime(row.original.startsAt)} → {row.original.endsAt ? formatDateTime(row.original.endsAt) : "no end"}
        </span>
      ),
    },
    {
      id: "actions",
      header: "",
      cell: ({ row }) =>
        canEdit && row.original.state !== "ENDED" ? (
          <ConfirmDialog
            trigger={<Button variant="ghost" size="sm">{row.original.state === "UPCOMING" ? "Withdraw" : "End now"}</Button>}
            title={row.original.state === "UPCOMING" ? "Withdraw this rule?" : "End this rule now?"}
            description="Sales from now on use the next most specific rule, or the category's rate."
            confirmLabel={row.original.state === "UPCOMING" ? "Withdraw" : "End rule"}
            destructive
            onConfirm={() => end.mutate(row.original.id)}
          />
        ) : null,
    },
  ], [canEdit, end, categoryLabel]);

  return (
    <>
      <PageHeader
        title="Commission"
        description="What the marketplace keeps from each sale. Categories set the usual rate; rules change it for a store, a category or everything, for a time."
        actions={canEdit && categories.data && <RuleDialog categories={categories.data} range={range.data} />}
      />
      {range.data && (
        <p className="rounded-xl border bg-card px-4 py-3 text-sm">
          The platform lets this marketplace charge between <span className="font-medium">{formatBps(range.data.minBps)}</span> and{" "}
          <span className="font-medium">{formatBps(range.data.maxBps)}</span>. Checkout keeps every rate inside this range.
        </p>
      )}
      <Tabs value={state} onValueChange={(v) => { setState(v as RuleState | "ALL"); setPage(0); }}>
        <TabsList>
          <TabsTrigger value="ACTIVE">In force</TabsTrigger>
          <TabsTrigger value="UPCOMING">Upcoming</TabsTrigger>
          <TabsTrigger value="ENDED">Ended</TabsTrigger>
          <TabsTrigger value="ALL">All</TabsTrigger>
        </TabsList>
      </Tabs>
      <DataTable
        columns={columns}
        data={rules.data?.content ?? []}
        isLoading={rules.isLoading}
        page={rules.data}
        onPageChange={setPage}
        emptyTitle="No rules here"
        emptyDescription="Without rules, each category's own rate applies."
      />
    </>
  );
}
