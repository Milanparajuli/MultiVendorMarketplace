"use client";

import type { ColumnDef } from "@tanstack/react-table";
import { ArrowLeftRight, Bell, History, MoreHorizontal, PackagePlus } from "lucide-react";
import Link from "next/link";
import { useMemo, useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { DataTable } from "@/components/shared/data-table";
import { SearchInput } from "@/components/shared/search-input";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from "@/components/ui/dropdown-menu";
import { Switch } from "@/components/ui/switch";
import { privateRoutePath } from "@/config/route-paths";
import { useDebounce } from "@/hooks/use-debounce";
import type { StockItem } from "../_schema/inventory.schema";
import { useStock } from "../_service/inventory.query";
import { MovementDialog } from "./movement-dialog";
import { MovementsSheet } from "./movements-sheet";
import { ThresholdDialog } from "./threshold-dialog";
import { TransferDialog } from "./transfer-dialog";
import { useWarehouses } from "../../../_service/warehouse.query";

type Open = { kind: "move" | "transfer" | "threshold" | "history"; item: StockItem } | null;

export function StockView({ vendorId }: { vendorId: string }) {
  const [search, setSearch] = useState("");
  const [low, setLow] = useState(false);
  const [page, setPage] = useState(0);
  const [open, setOpen] = useState<Open>(null);
  const warehouses = useWarehouses(vendorId);
  const several = (warehouses.data?.filter((w) => w.active).length ?? 0) > 1;
  const q = useDebounce(search.trim());
  const stock = useStock(vendorId, { q: q || undefined, lowStock: low || undefined, page, size: 20 });

  const columns = useMemo<ColumnDef<StockItem, unknown>[]>(() => [
    {
      header: "SKU",
      cell: ({ row }) => (
        <div>
          <Link href={privateRoutePath.seller.product(vendorId, row.original.productId)} className="font-mono font-medium hover:text-primary">{row.original.sku}</Link>
          {row.original.lowStock && <Badge variant="destructive" className="ml-2">Low</Badge>}
        </div>
      ),
    },
    { header: "Free to sell", cell: ({ row }) => <span className="font-medium tabular-nums">{row.original.available}</span> },
    { header: "On hand", cell: ({ row }) => <span className="tabular-nums">{row.original.physical}</span> },
    { header: "Held for orders", cell: ({ row }) => <span className="tabular-nums text-muted-foreground">{row.original.reserved}</span> },
    { header: "Damaged", cell: ({ row }) => <span className="tabular-nums text-muted-foreground">{row.original.damaged}</span> },
    { header: "Alert at", cell: ({ row }) => <span className="tabular-nums text-muted-foreground">{row.original.lowStockThreshold}</span> },
    {
      id: "actions",
      header: "",
      cell: ({ row }) => (
        <div className="flex justify-end gap-1">
          <Button size="sm" variant="outline" onClick={() => setOpen({ kind: "move", item: row.original })}><PackagePlus /> Update</Button>
          <DropdownMenu>
            <DropdownMenuTrigger asChild><Button variant="ghost" size="icon-sm" aria-label={`More for ${row.original.sku}`}><MoreHorizontal /></Button></DropdownMenuTrigger>
            <DropdownMenuContent align="end">
              <DropdownMenuItem onSelect={() => setOpen({ kind: "history", item: row.original })}><History /> History and locations</DropdownMenuItem>
              {several && row.original.physical > 0 && <DropdownMenuItem onSelect={() => setOpen({ kind: "transfer", item: row.original })}><ArrowLeftRight /> Move between warehouses</DropdownMenuItem>}
              <DropdownMenuItem onSelect={() => setOpen({ kind: "threshold", item: row.original })}><Bell /> Low-stock alert</DropdownMenuItem>
            </DropdownMenuContent>
          </DropdownMenu>
        </div>
      ),
    },
  ], [vendorId, several]);

  return (
    <>
      <PageHeader title="Stock" description="Units per variant. Orders hold units until they ship or are cancelled." />
      <div className="flex flex-col gap-3 sm:flex-row sm:items-center">
        <SearchInput value={search} onChange={(v) => { setSearch(v); setPage(0); }} placeholder="Search by SKU" />
        <label className="flex items-center gap-2 text-sm"><Switch checked={low} onCheckedChange={(v) => { setLow(v); setPage(0); }} /> Only low stock</label>
      </div>
      <DataTable columns={columns} data={stock.data?.content ?? []} isLoading={stock.isLoading} page={stock.data} onPageChange={setPage}
        emptyTitle={low ? "Nothing is low" : "No variants yet"} emptyDescription={low ? undefined : "Variants appear here when you create products."} />
      {open?.kind === "move" && <MovementDialog vendorId={vendorId} item={open.item} onClose={() => setOpen(null)} />}
      {open?.kind === "transfer" && <TransferDialog vendorId={vendorId} item={open.item} onClose={() => setOpen(null)} />}
      {open?.kind === "threshold" && <ThresholdDialog vendorId={vendorId} item={open.item} onClose={() => setOpen(null)} />}
      {open?.kind === "history" && <MovementsSheet vendorId={vendorId} item={open.item} onClose={() => setOpen(null)} />}
    </>
  );
}
