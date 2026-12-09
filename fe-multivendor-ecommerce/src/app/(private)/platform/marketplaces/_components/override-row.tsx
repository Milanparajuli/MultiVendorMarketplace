"use client";

import { RotateCcw, SlidersHorizontal } from "lucide-react";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import type { ApiDetail } from "@/lib/api-request";
import { formatDateTime } from "@/lib/utils";
import type { Tenant, TenantOverride } from "../_schema/marketplace.schema";
import { useTenantMutation } from "../_service/marketplace.query";
import { OverrideDialog, type OverrideTarget } from "./override-dialog";

interface OverrideRowProps {
  tenant: Tenant;
  target: OverrideTarget;
  description: string;
  planValue: string;
  effectiveValue: React.ReactNode;
  override?: TenantOverride;
  clearApi: ApiDetail;
}

/** One feature, limit or rule: what the plan says, what applies now, and the override that explains a difference. */
export function OverrideRow({ tenant, target, description, planValue, effectiveValue, override, clearApi }: OverrideRowProps) {
  const clear = useTenantMutation<void>(tenant.id, clearApi, () => ({ pathParams: { name: target.name } }));
  const closed = tenant.status === "TERMINATED";
  return (
    <div className="grid gap-3 py-4 first:pt-0 last:pb-0 md:grid-cols-[minmax(0,2fr)_minmax(0,1fr)_minmax(0,1fr)_auto] md:items-center">
      <div className="min-w-0 space-y-1">
        <p className="font-medium">{target.label}</p>
        <p className="text-sm text-muted-foreground">{description}</p>
        {override && (
          <p className="text-xs text-muted-foreground">
            <Badge variant="secondary" className="mr-1.5 rounded-full bg-amber-500/10 text-amber-700 dark:text-amber-400">Override</Badge>
            {override.reason}
            {override.expiresAt ? ` · until ${formatDateTime(override.expiresAt)}` : " · no end"}
          </p>
        )}
      </div>
      <div className="text-sm">
        <p className="text-xs text-muted-foreground md:hidden">Plan</p>
        <p className="text-muted-foreground">{planValue}</p>
      </div>
      <div className="text-sm">
        <p className="text-xs text-muted-foreground md:hidden">Now</p>
        <div className="font-medium">{effectiveValue}</div>
      </div>
      <div className="flex gap-1 md:justify-end">
        <OverrideDialog
          tenant={tenant}
          target={target}
          trigger={<Button variant="outline" size="sm" disabled={closed}><SlidersHorizontal /> Override</Button>}
        />
        {override && (
          <ConfirmDialog
            trigger={<Button variant="ghost" size="icon-sm" aria-label="Remove override" disabled={closed || clear.isPending}><RotateCcw /></Button>}
            title={`Remove the override on ${target.label}?`}
            description="The plan decides again, within seconds."
            confirmLabel="Remove override"
            onConfirm={() => clear.mutate()}
          />
        )}
      </div>
    </div>
  );
}

export function OverrideListHeader() {
  return (
    <div className="hidden border-b pb-2 text-xs font-medium uppercase tracking-wide text-muted-foreground md:grid md:grid-cols-[minmax(0,2fr)_minmax(0,1fr)_minmax(0,1fr)_auto]">
      <span />
      <span>Plan</span>
      <span>Now</span>
      <span className="w-36" />
    </div>
  );
}
