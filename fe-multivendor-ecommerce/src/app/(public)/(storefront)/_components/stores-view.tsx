"use client";

import { Store } from "lucide-react";
import Link from "next/link";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { EmptyState } from "@/components/shared/empty-state";
import { SearchInput } from "@/components/shared/search-input";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { publicRoutePath } from "@/config/route-paths";
import { useDebounce } from "@/hooks/use-debounce";
import { useShopStores } from "../_service/shop.query";
import { StoreLogo } from "./store-logo";

export function StoresView() {
  const [search, setSearch] = useState("");
  const q = useDebounce(search.trim());
  const stores = useShopStores(q || undefined);
  const rows = stores.data?.pages.flatMap((p) => p.content) ?? [];
  return (
    <>
      <PageHeader title="Stores" description="Every store selling here." actions={<SearchInput value={search} onChange={setSearch} placeholder="Find a store" />} />
      {stores.isLoading && <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">{Array.from({ length: 6 }, (_, i) => <Skeleton key={i} className="h-28 rounded-2xl" />)}</div>}
      {!stores.isLoading && rows.length === 0 && <EmptyState icon={Store} title="No stores found" />}
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
        {rows.map((s) => (
          <Link key={s.id} href={publicRoutePath.store(s.slug)} className="flex gap-4 rounded-2xl border bg-card p-4 shadow-sm transition-shadow hover:shadow-md">
            <StoreLogo name={s.displayName} src={s.logoUrl} className="size-14 shrink-0" />
            <div className="min-w-0">
              <p className="truncate font-medium">{s.displayName}</p>
              {s.description && <p className="line-clamp-2 text-sm text-muted-foreground">{s.description}</p>}
            </div>
          </Link>
        ))}
      </div>
      {stores.hasNextPage && <Button variant="outline" className="self-center" disabled={stores.isFetchingNextPage} onClick={() => void stores.fetchNextPage()}>Show more</Button>}
    </>
  );
}
