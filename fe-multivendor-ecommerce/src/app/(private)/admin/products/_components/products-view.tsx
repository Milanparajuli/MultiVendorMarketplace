"use client";

import type { ColumnDef } from "@tanstack/react-table";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { DataTable } from "@/components/shared/data-table";
import { PRODUCT_STATUS } from "@/components/shared/product-status";
import { ProductThumb } from "@/components/shared/product-thumb";
import { SearchInput } from "@/components/shared/search-input";
import { Tabs, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { privateRoutePath } from "@/config/route-paths";
import { useDebounce } from "@/hooks/use-debounce";
import { formatCurrency, formatDateTime } from "@/lib/utils";
import type { ProductRow, ProductStatus } from "../_schema/product.schema";
import { useProducts } from "../_service/product.query";

const price = (p: ProductRow) =>
  p.minPrice === null ? "—" : p.minPrice === p.maxPrice ? formatCurrency(p.minPrice) : `${formatCurrency(p.minPrice)} – ${formatCurrency(p.maxPrice ?? p.minPrice)}`;

const columns: ColumnDef<ProductRow, unknown>[] = [
  {
    header: "Product",
    cell: ({ row }) => (
      <div className="flex items-center gap-3">
        <ProductThumb src={row.original.imageUrl} alt="" className="size-10 shrink-0" />
        <div className="min-w-0">
          <p className="truncate font-medium">{row.original.title}</p>
          <p className="text-xs text-muted-foreground">{row.original.variantCount} variant{row.original.variantCount === 1 ? "" : "s"}</p>
        </div>
      </div>
    ),
  },
  { header: "Price", cell: ({ row }) => <span className="whitespace-nowrap tabular-nums">{price(row.original)}</span> },
  { header: "Submitted", cell: ({ row }) => <span className="whitespace-nowrap text-muted-foreground">{row.original.submittedAt ? formatDateTime(row.original.submittedAt) : "—"}</span> },
];

const TABS: ProductStatus[] = ["PENDING_APPROVAL", "ACTIVE", "REJECTED", "HIDDEN", "REMOVED"];

export function ProductsView() {
  const router = useRouter();
  const [status, setStatus] = useState<ProductStatus>("PENDING_APPROVAL");
  const [search, setSearch] = useState("");
  const [page, setPage] = useState(0);
  const q = useDebounce(search.trim());
  const products = useProducts({ status, q: q || undefined, page });
  return (
    <>
      <PageHeader title="Product review" description="Stores' new and changed listings wait here, oldest first. Approved products go live at once." />
      <div className="flex flex-col justify-between gap-2 md:flex-row">
        <Tabs value={status} onValueChange={(v) => { setStatus(v as ProductStatus); setPage(0); }}>
          <TabsList className="flex-wrap">
            {TABS.map((s) => <TabsTrigger key={s} value={s}>{PRODUCT_STATUS[s].label}</TabsTrigger>)}
          </TabsList>
        </Tabs>
        <SearchInput value={search} onChange={(v) => { setSearch(v); setPage(0); }} placeholder="Search titles" />
      </div>
      <DataTable
        columns={columns}
        data={products.data?.content ?? []}
        isLoading={products.isLoading}
        page={products.data}
        onPageChange={setPage}
        onRowClick={(p) => router.push(privateRoutePath.admin.product(p.id))}
        emptyTitle={status === "PENDING_APPROVAL" ? "Nothing waiting for review" : "No products here"}
      />
    </>
  );
}
