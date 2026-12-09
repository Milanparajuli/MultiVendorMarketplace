"use client";

import { PackageSearch } from "lucide-react";
import { EmptyState } from "@/components/shared/empty-state";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import type { ProductFilters } from "../_schema/shop.schema";
import { useShopProducts } from "../_service/shop.query";
import { ProductCard } from "@/components/storefront/product-card";

/** Products matching the filters, a page at a time. */
export function ProductGrid({ filters, size = 24, showStore = true, more = true }: { filters: ProductFilters; size?: number; showStore?: boolean; more?: boolean }) {
  const products = useShopProducts(filters, size);
  const rows = products.data?.pages.flatMap((p) => p.content) ?? [];
  if (products.isLoading) {
    return <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 md:gap-4 lg:grid-cols-4 xl:grid-cols-5">{Array.from({ length: 10 }, (_, i) => <Skeleton key={i} className="aspect-[3/4] rounded-2xl" />)}</div>;
  }
  if (rows.length === 0) return <EmptyState icon={PackageSearch} title="No products found" description="Try other words or fewer filters." />;
  return (
    <div className="flex flex-col gap-6">
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 md:gap-4 lg:grid-cols-4 xl:grid-cols-5">
        {rows.map((p) => <ProductCard key={p.id} product={p} showStore={showStore} />)}
      </div>
      {more && products.hasNextPage && (
        <Button variant="outline" className="self-center" disabled={products.isFetchingNextPage} onClick={() => void products.fetchNextPage()}>
          {products.isFetchingNextPage ? "Loading…" : "Show more"}
        </Button>
      )}
    </div>
  );
}
