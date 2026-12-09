"use client";

import { ArrowRight } from "lucide-react";
import Link from "next/link";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { privateRoutePath, publicRoutePath } from "@/config/route-paths";
import { usePublicCategories } from "@/lib/catalog/categories.query";
import { useShopStores } from "../_service/shop.query";
import { ProductGrid } from "./product-grid";
import { StoreLogo } from "./store-logo";

function Section({ title, href, children }: { title: string; href?: string; children: React.ReactNode }) {
  return (
    <section className="flex flex-col gap-4">
      <div className="flex items-end justify-between">
        <h2 className="text-xl font-semibold tracking-tight">{title}</h2>
        {href && <Link href={href} className="flex items-center gap-1 text-sm text-primary hover:underline">See all <ArrowRight className="size-3.5" /></Link>}
      </div>
      {children}
    </section>
  );
}

export function StorefrontHomeView({ marketplace }: { marketplace: string }) {
  const categories = usePublicCategories();
  const stores = useShopStores(undefined);
  const top = (categories.data ?? []).filter((c) => c.depth === 0);
  const storeCards = stores.data?.pages[0]?.content.slice(0, 6) ?? [];
  return (
    <>
      <section className="relative overflow-hidden rounded-3xl border bg-gradient-to-br from-primary/15 via-card to-card px-6 py-12 shadow-sm md:px-12 md:py-16">
        <p className="text-sm font-medium text-primary">{marketplace}</p>
        <h1 className="mt-2 max-w-2xl text-3xl font-semibold tracking-tight md:text-5xl">Everything from local stores, in one cart.</h1>
        <p className="mt-3 max-w-xl text-muted-foreground">Order from several stores at once and pay once. Each store packs and ships its own part.</p>
        <div className="mt-6 flex flex-wrap gap-2">
          <Button size="lg" asChild><Link href={publicRoutePath.products}>Start shopping</Link></Button>
          <Button size="lg" variant="outline" asChild><Link href={privateRoutePath.seller.home}>Sell here</Link></Button>
        </div>
      </section>

      {(categories.isLoading || top.length > 0) && (
        <Section title="Shop by category">
          <div className="flex flex-wrap gap-2">
            {categories.isLoading && Array.from({ length: 5 }, (_, i) => <Skeleton key={i} className="h-9 w-28 rounded-full" />)}
            {top.map((c) => (
              <Link key={c.id} href={`${publicRoutePath.products}?categoryId=${c.id}`} className="rounded-full border bg-card px-4 py-2 text-sm shadow-sm transition-colors hover:border-primary hover:text-primary">
                {c.name}
              </Link>
            ))}
          </div>
        </Section>
      )}

      <Section title="New arrivals" href={publicRoutePath.products}>
        <ProductGrid filters={{ sort: "newest" }} size={10} more={false} />
      </Section>

      {storeCards.length > 0 && (
        <Section title="Stores" href={publicRoutePath.stores}>
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
            {storeCards.map((s) => (
              <Link key={s.id} href={publicRoutePath.store(s.slug)} className="flex flex-col items-center gap-2 rounded-2xl border bg-card p-4 text-center shadow-sm transition-shadow hover:shadow-md">
                <StoreLogo name={s.displayName} src={s.logoUrl} className="size-14" />
                <p className="line-clamp-2 text-sm font-medium">{s.displayName}</p>
              </Link>
            ))}
          </div>
        </Section>
      )}
    </>
  );
}
