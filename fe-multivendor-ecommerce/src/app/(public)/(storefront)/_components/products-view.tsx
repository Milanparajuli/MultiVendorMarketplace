"use client";

import { SlidersHorizontal, X } from "lucide-react";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Switch } from "@/components/ui/switch";
import { usePublicCategories } from "@/lib/catalog/categories.query";
import type { ProductFilters, ProductSort } from "../_schema/shop.schema";
import { ProductGrid } from "./product-grid";

const SORTS: { value: ProductSort; label: string }[] = [
  { value: "newest", label: "Newest" },
  { value: "price_asc", label: "Price: low to high" },
  { value: "price_desc", label: "Price: high to low" },
];
const UUID = /^[0-9a-f-]{36}$/i;
const money = (v: string | null) => (v && /^\d{1,8}$/.test(v) ? Number(v) : undefined);

/** Filters live in the address, so a search can be shared and the back button works. */
function useFilters(): [ProductFilters, (patch: Record<string, string | undefined>) => void] {
  const params = useSearchParams();
  const router = useRouter();
  const pathname = usePathname();
  const category = params.get("categoryId");
  const sort = params.get("sort");
  const filters: ProductFilters = {
    q: params.get("q")?.slice(0, 100) || undefined,
    categoryId: category && UUID.test(category) ? category : undefined,
    minPrice: money(params.get("minPrice")),
    maxPrice: money(params.get("maxPrice")),
    inStock: params.get("inStock") === "true" || undefined,
    sort: SORTS.some((s) => s.value === sort) ? (sort as ProductSort) : "newest",
  };
  const set = (patch: Record<string, string | undefined>) => {
    const next = new URLSearchParams(params);
    for (const [k, v] of Object.entries(patch)) {
      if (v) next.set(k, v);
      else next.delete(k);
    }
    router.replace(`${pathname}${next.size ? `?${next}` : ""}`, { scroll: false });
  };
  return [filters, set];
}

export function ProductsView() {
  const [filters, set] = useFilters();
  const categories = usePublicCategories();
  const [min, setMin] = useState(filters.minPrice?.toString() ?? "");
  const [max, setMax] = useState(filters.maxPrice?.toString() ?? "");
  const [showFilters, setShowFilters] = useState(false);
  const category = categories.data?.find((c) => c.id === filters.categoryId);

  const panel = (
    <div className="flex flex-col gap-5">
      <div className="grid gap-2">
        <Label>Category</Label>
        <Select value={filters.categoryId ?? "ALL"} onValueChange={(v) => set({ categoryId: v === "ALL" ? undefined : v })}>
          <SelectTrigger className="w-full bg-card"><SelectValue /></SelectTrigger>
          <SelectContent>
            <SelectItem value="ALL">All categories</SelectItem>
            {categories.data?.map((c) => <SelectItem key={c.id} value={c.id}>{c.label}</SelectItem>)}
          </SelectContent>
        </Select>
      </div>
      <form className="grid gap-2" onSubmit={(e) => { e.preventDefault(); set({ minPrice: money(min)?.toString(), maxPrice: money(max)?.toString() }); }}>
        <Label>Price (Rs)</Label>
        <div className="flex items-center gap-2">
          <Input inputMode="numeric" placeholder="Min" value={min} onChange={(e) => setMin(e.target.value.replace(/\D/g, "").slice(0, 8))} className="bg-card" aria-label="Minimum price" />
          <span className="text-muted-foreground">–</span>
          <Input inputMode="numeric" placeholder="Max" value={max} onChange={(e) => setMax(e.target.value.replace(/\D/g, "").slice(0, 8))} className="bg-card" aria-label="Maximum price" />
        </div>
        <Button type="submit" variant="outline" size="sm">Apply</Button>
      </form>
      <label className="flex items-center gap-2 text-sm">
        <Switch checked={Boolean(filters.inStock)} onCheckedChange={(v) => set({ inStock: v ? "true" : undefined })} /> In stock only
      </label>
    </div>
  );

  const chips = [
    filters.q && { key: "q", label: `“${filters.q}”` },
    category && { key: "categoryId", label: category.name },
    (filters.minPrice !== undefined || filters.maxPrice !== undefined) && { key: "price", label: `Rs ${filters.minPrice ?? 0} – ${filters.maxPrice ?? "any"}` },
    filters.inStock && { key: "inStock", label: "In stock" },
  ].filter(Boolean) as { key: string; label: string }[];

  return (
    <>
      <PageHeader
        title={filters.q ? `Results for “${filters.q}”` : (category?.name ?? "All products")}
        actions={
          <div className="flex items-center gap-2">
            <Button variant="outline" size="sm" className="lg:hidden" onClick={() => setShowFilters((v) => !v)}><SlidersHorizontal /> Filters</Button>
            <Select value={filters.sort} onValueChange={(v) => set({ sort: v === "newest" ? undefined : v })}>
              <SelectTrigger className="h-9 w-48 bg-card" aria-label="Sort"><SelectValue /></SelectTrigger>
              <SelectContent>{SORTS.map((s) => <SelectItem key={s.value} value={s.value}>{s.label}</SelectItem>)}</SelectContent>
            </Select>
          </div>
        }
      />
      {chips.length > 0 && (
        <div className="flex flex-wrap gap-2">
          {chips.map((c) => (
            <Badge key={c.key} variant="secondary" className="gap-1 py-1 pr-1">
              {c.label}
              <button type="button" aria-label={`Remove ${c.label}`} className="rounded-full p-0.5 hover:bg-background"
                onClick={() => { if (c.key === "price") { setMin(""); setMax(""); set({ minPrice: undefined, maxPrice: undefined }); } else set({ [c.key]: undefined }); }}>
                <X className="size-3" />
              </button>
            </Badge>
          ))}
        </div>
      )}
      <div className="grid gap-6 lg:grid-cols-[220px_minmax(0,1fr)]">
        <aside className={showFilters ? "block" : "hidden lg:block"}>{panel}</aside>
        <ProductGrid filters={filters} />
      </div>
    </>
  );
}
