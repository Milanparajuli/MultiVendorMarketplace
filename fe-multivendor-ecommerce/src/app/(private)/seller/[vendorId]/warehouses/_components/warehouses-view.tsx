"use client";

import { MapPin, Pencil, Plus, Star, Warehouse as WarehouseIcon } from "lucide-react";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/utils";
import { warehouseAPI, type Warehouse } from "../../../_service/warehouse.api";
import { useWarehouseAction, useWarehouses } from "../../../_service/warehouse.query";
import { WarehouseDialog } from "./warehouse-dialog";

export function WarehousesView({ vendorId }: { vendorId: string }) {
  const warehouses = useWarehouses(vendorId);
  const [editing, setEditing] = useState<Warehouse | "new" | null>(null);
  const byId = (warehouseId: string) => ({ pathParams: { warehouseId } });
  const makeMain = useWarehouseAction(vendorId, warehouseAPI.makeMain, byId);
  const close = useWarehouseAction(vendorId, warehouseAPI.close, byId);
  const open = useWarehouseAction(vendorId, warehouseAPI.open, byId);
  if (warehouses.isLoading) return <PageSkeleton />;
  return (
    <>
      <PageHeader title="Warehouses" description="Where you keep stock. New stock goes to the main warehouse unless you pick another, and orders ship from the main warehouse first."
        actions={(warehouses.data?.length ?? 0) < 20 && <Button onClick={() => setEditing("new")}><Plus /> Add warehouse</Button>} />
      <div className="grid gap-3 md:grid-cols-2 xl:grid-cols-3">
        {warehouses.data?.map((w) => {
          const place = [w.area, w.city, w.district, w.province].filter(Boolean).join(", ");
          return (
            <article key={w.id} className={cn("flex flex-col gap-3 rounded-2xl border bg-card p-4 shadow-sm", !w.active && "opacity-70")}>
              <div className="flex items-start justify-between gap-2">
                <div className="flex items-center gap-2">
                  <span className="flex size-9 items-center justify-center rounded-lg bg-muted"><WarehouseIcon className="size-4" /></span>
                  <div>
                    <p className="font-medium">{w.name}</p>
                    <p className="font-mono text-xs text-muted-foreground">{w.code}</p>
                  </div>
                </div>
                <div className="flex gap-1">
                  {w.main && <Badge><Star /> Main</Badge>}
                  {!w.active && <Badge variant="outline">Closed</Badge>}
                </div>
              </div>
              {place && <p className="flex items-start gap-1.5 text-sm text-muted-foreground"><MapPin className="mt-0.5 size-3.5 shrink-0" /> {place}</p>}
              <dl className="grid grid-cols-3 gap-2 rounded-xl bg-muted/50 p-3 text-center text-sm">
                <div><dt className="text-xs text-muted-foreground">Units</dt><dd className="font-semibold tabular-nums">{w.units}</dd></div>
                <div><dt className="text-xs text-muted-foreground">Products</dt><dd className="font-semibold tabular-nums">{w.skus}</dd></div>
                <div><dt className="text-xs text-muted-foreground">Damaged</dt><dd className="font-semibold tabular-nums">{w.damaged}</dd></div>
              </dl>
              <div className="mt-auto flex flex-wrap justify-end gap-1">
                <Button variant="ghost" size="sm" onClick={() => setEditing(w)}><Pencil /> Edit</Button>
                {w.active && !w.main && <Button variant="ghost" size="sm" disabled={makeMain.isPending} onClick={() => makeMain.mutate(w.id)}>Make main</Button>}
                {w.active && !w.main && (
                  <ConfirmDialog trigger={<Button variant="ghost" size="sm">Close</Button>} title={`Close ${w.name}?`}
                    description="Only an empty warehouse can close: move or count out its stock first. You can open it again later." confirmLabel="Close" onConfirm={() => close.mutate(w.id)} />
                )}
                {!w.active && <Button variant="ghost" size="sm" disabled={open.isPending} onClick={() => open.mutate(w.id)}>Open again</Button>}
              </div>
            </article>
          );
        })}
      </div>
      {editing && <WarehouseDialog vendorId={vendorId} warehouse={editing === "new" ? undefined : editing} onClose={() => setEditing(null)} />}
    </>
  );
}
