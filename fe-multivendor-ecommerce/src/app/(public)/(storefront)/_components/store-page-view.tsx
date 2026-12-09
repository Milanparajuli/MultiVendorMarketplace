"use client";

import { Mail, Phone } from "lucide-react";
import Link from "next/link";
import { EmptyState } from "@/components/shared/empty-state";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { Button } from "@/components/ui/button";
import { publicRoutePath } from "@/config/route-paths";
import { formatDate } from "@/lib/utils";
import { useShopStore } from "../_service/shop.query";
import { ProductGrid } from "./product-grid";
import { StoreLogo } from "./store-logo";

export function StorePageView({ slug }: { slug: string }) {
  const store = useShopStore(slug);
  if (store.isLoading) return <PageSkeleton />;
  if (!store.data) return <EmptyState title="This store is not open" action={<Button asChild><Link href={publicRoutePath.stores}>All stores</Link></Button>} />;
  const s = store.data;
  return (
    <>
      <section className="flex flex-col gap-5 rounded-3xl border bg-card p-6 shadow-sm md:flex-row md:items-start">
        <StoreLogo name={s.displayName} src={s.logoUrl} className="size-20 shrink-0" />
        <div className="min-w-0 flex-1 space-y-2">
          <h1 className="text-2xl font-semibold tracking-tight">{s.displayName}</h1>
          {s.memberSince && <p className="text-sm text-muted-foreground">Selling here since {formatDate(s.memberSince)}</p>}
          {s.description && <p className="max-w-3xl text-sm whitespace-pre-line">{s.description}</p>}
          <div className="flex flex-wrap gap-4 pt-1 text-sm text-muted-foreground">
            {s.supportEmail && <a href={`mailto:${s.supportEmail}`} className="inline-flex items-center gap-1.5 hover:text-foreground"><Mail className="size-4" /> {s.supportEmail}</a>}
            {s.supportPhone && <a href={`tel:${s.supportPhone}`} className="inline-flex items-center gap-1.5 hover:text-foreground"><Phone className="size-4" /> {s.supportPhone}</a>}
          </div>
        </div>
        {s.returnPolicy && (
          <div className="rounded-2xl bg-muted/60 p-4 text-sm md:max-w-xs">
            <p className="mb-1 font-medium">Returns</p>
            <p className="whitespace-pre-line text-muted-foreground">{s.returnPolicy}</p>
          </div>
        )}
      </section>
      <section className="flex flex-col gap-4">
        <h2 className="text-xl font-semibold tracking-tight">Products</h2>
        <ProductGrid filters={{ vendorId: s.id, sort: "newest" }} showStore={false} />
      </section>
    </>
  );
}
