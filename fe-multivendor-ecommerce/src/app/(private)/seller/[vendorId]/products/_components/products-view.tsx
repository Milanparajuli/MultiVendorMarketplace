"use client";

import type { ColumnDef } from "@tanstack/react-table";
import { Plus } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { DataTable } from "@/components/shared/data-table";
import { PRODUCT_STATUS } from "@/components/shared/product-status";
import { ProductThumb } from "@/components/shared/product-thumb";
import { SearchInput } from "@/components/shared/search-input";
import { StatusBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { Tabs, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { privateRoutePath } from "@/config/route-paths";
import { useDebounce } from "@/hooks/use-debounce";
import { formatCurrency, formatDate } from "@/lib/utils";
import type { ProductRow } from "../_schema/product.schema";
import { useSellerProducts } from "../_service/product.query";

const TABS = ["ALL", "ACTIVE", "PENDING_APPROVAL", "DRAFT", "REJECTED", "HIDDEN"] as const;

const price = (p: ProductRow) => (p.minPrice === p.maxPrice ? formatCurrency(p.minPrice) : `${formatCurrency(p.minPrice)} – ${formatCurrency(p.maxPrice)}`);

const columns: ColumnDef<ProductRow, unknown>[] = [
  {
    header: "Product",
    cell: ({ row }) => (
      <div className="flex items-center gap-3">
        <ProductThumb src={row.original.imageUrl} alt="" className="size-10 shrink-0" />
        <div className="min-w-0">
          <p className="truncate font-medium">{row.original.title}</p>
          <p className="text-xs text-muted-foreground">{row.original.hasVariants ? `${row.original.variantCount} variant${row.original.variantCount === 1 ? "" : "s"}` : "Single item"}</p>
        </div>
      </div>
    ),
  },
  { header: "Status", cell: ({ row }) => <StatusBadge value={row.original.status} map={PRODUCT_STATUS} /> },
  { header: "Price", cell: ({ row }) => <span className="tabular-nums">{price(row.original)}</span> },
  { header: "Updated", cell: ({ row }) => <span className="text-muted-foreground">{formatDate(row.original.updatedAt)}</span> },
];

export function ProductsView({ vendorId }: { vendorId: string }) {
  const router = useRouter();
  const [tab, setTab] = useState<string>("ALL");
  const [search, setSearch] = useState("");
  const [page, setPage] = useState(0);
  const q = useDebounce(search.trim());
  const products = useSellerProducts(vendorId, { status: tab === "ALL" ? undefined : tab, q: q || undefined, page, size: 20 });
  return (
    <>
      <PageHeader title="Products" description="Everything your store lists, in any state."
        actions={<Button asChild><Link href={privateRoutePath.seller.newProduct(vendorId)}><Plus /> New product</Link></Button>} />
      <div className="flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between">
        <Tabs value={tab} onValueChange={(v) => { setTab(v); setPage(0); }}>
          <TabsList className="flex-wrap">{TABS.map((t) => <TabsTrigger key={t} value={t}>{t === "ALL" ? "All" : PRODUCT_STATUS[t].label}</TabsTrigger>)}</TabsList>
        </Tabs>
        <SearchInput value={search} onChange={(v) => { setSearch(v); setPage(0); }} placeholder="Search by title" />
      </div>
      <DataTable columns={columns} data={products.data?.content ?? []} isLoading={products.isLoading} page={products.data} onPageChange={setPage}
        onRowClick={(p) => router.push(privateRoutePath.seller.product(vendorId, p.id))} emptyTitle="No products here" emptyDescription="Create your first product to start selling." />
    </>
  );
}
