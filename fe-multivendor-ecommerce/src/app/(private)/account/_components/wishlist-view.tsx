"use client";

import { useQuery } from "@tanstack/react-query";
import { Heart } from "lucide-react";
import Link from "next/link";
import { PageHeader } from "@/components/layout/page-header";
import { EmptyState } from "@/components/shared/empty-state";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { Button } from "@/components/ui/button";
import { publicRoutePath } from "@/config/route-paths";
import { apiRequest } from "@/lib/api-request";
import { wishlistAPI } from "@/lib/wishlist/wishlist";
import type { ProductCard as Card } from "@/lib/catalog/product-card";
import { ProductCard } from "@/components/storefront/product-card";

export function WishlistView() {
  const list = useQuery({ queryKey: [wishlistAPI.getList.actionName], queryFn: () => apiRequest<Card[]>({ apiDetails: wishlistAPI.getList }), select: (r) => r.data });
  return (
    <>
      <PageHeader title="Wishlist" description="Products you saved. Ones taken off sale drop off the list." />
      {list.isLoading && <PageSkeleton />}
      {list.data?.length === 0 && <EmptyState icon={Heart} title="Nothing saved yet" description="Tap the heart on a product to keep it here." action={<Button asChild><Link href={publicRoutePath.products}>Browse products</Link></Button>} />}
      {!!list.data?.length && <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 xl:grid-cols-4">{list.data.map((p) => <ProductCard key={p.id} product={p} />)}</div>}
    </>
  );
}
