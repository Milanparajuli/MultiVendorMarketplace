"use client";

import { Sheet, SheetContent, SheetDescription, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { Skeleton } from "@/components/ui/skeleton";
import { Button } from "@/components/ui/button";
import { cn, formatDateTime } from "@/lib/utils";
import type { StockItem } from "../_schema/inventory.schema";
import { useHoldings, useMovements } from "../_service/inventory.query";

const LABEL: Record<string, string> = {
  RESTOCK: "Restocked", ADJUSTMENT: "Corrected", COUNT: "Counted", DAMAGE: "Damaged", RESERVE: "Held for an order", RELEASE: "Hold released",
  EXPIRE: "Hold expired", DISPATCH: "Shipped", RETURN_RESTOCK: "Returned to stock", RETURN_DAMAGED: "Returned damaged", TRANSFER: "Moved",
};

const signed = (n: number) => (n > 0 ? `+${n}` : String(n));

/** Every change to one variant's stock, newest first, with who or what made it. */
export function MovementsSheet({ vendorId, item, onClose }: { vendorId: string; item: StockItem; onClose: () => void }) {
  const history = useMovements(vendorId, item.variantId);
  const holdings = useHoldings(vendorId, item.variantId);
  const rows = history.data?.pages.flatMap((p) => p.content) ?? [];
  return (
    <Sheet open onOpenChange={(o) => !o && onClose()}>
      <SheetContent className="w-full overflow-y-auto sm:max-w-md">
        <SheetHeader>
          <SheetTitle>History of {item.sku}</SheetTitle>
          <SheetDescription>Now {item.physical} on hand, {item.reserved} held, {item.damaged} damaged.</SheetDescription>
        </SheetHeader>
        <div className="px-4 pb-4">
          {(holdings.data?.length ?? 0) > 0 && (
            <section className="mb-4 rounded-xl border p-3">
              <h3 className="mb-2 text-xs font-medium text-muted-foreground">Where the units are</h3>
              <ul className="space-y-1 text-sm">
                {holdings.data?.map((h) => (
                  <li key={h.warehouseId} className="flex justify-between gap-2">
                    <span>{h.name}{h.main ? " (main)" : ""}</span>
                    <span className="tabular-nums">{h.physical}{h.damaged ? <span className="text-muted-foreground"> · {h.damaged} damaged</span> : null}</span>
                  </li>
                ))}
              </ul>
            </section>
          )}
          {history.isLoading && <Skeleton className="h-40" />}
          {!history.isLoading && rows.length === 0 && <p className="text-sm text-muted-foreground">No changes yet.</p>}
          <ol className="divide-y">
            {rows.map((m) => {
              const delta = m.physicalDelta || m.reservedDelta || m.damagedDelta;
              return (
                <li key={m.id} className="flex items-start justify-between gap-3 py-2.5 text-sm">
                  <div className="min-w-0">
                    <p className="font-medium">{LABEL[m.movementType] ?? m.movementType}</p>
                    <p className="text-xs text-muted-foreground">{formatDateTime(m.createdAt)}{m.warehouseName ? ` · ${m.warehouseName}${m.toWarehouseName ? ` → ${m.toWarehouseName}` : ""}` : ""}{m.reference ? ` · ${m.reference}` : ""}{m.reason ? ` · ${m.reason}` : ""}</p>
                  </div>
                  <div className="text-right">
                    <p className={cn("font-medium tabular-nums", delta > 0 ? "text-emerald-600" : delta < 0 ? "text-destructive" : "")}>{signed(delta)}</p>
                    <p className="text-xs text-muted-foreground tabular-nums">{m.physicalAfter} on hand</p>
                  </div>
                </li>
              );
            })}
          </ol>
          {history.hasNextPage && <Button variant="outline" className="mt-2 w-full" disabled={history.isFetchingNextPage} onClick={() => void history.fetchNextPage()}>Older changes</Button>}
        </div>
      </SheetContent>
    </Sheet>
  );
}
