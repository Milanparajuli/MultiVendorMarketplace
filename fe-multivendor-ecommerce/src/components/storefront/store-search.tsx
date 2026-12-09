"use client";

import { Search } from "lucide-react";
import { useRouter, useSearchParams } from "next/navigation";
import { useState } from "react";
import { Input } from "@/components/ui/input";
import { publicRoutePath } from "@/config/route-paths";

export function StoreSearch({ className }: { className?: string }) {
  const router = useRouter();
  const [q, setQ] = useState(useSearchParams().get("q") ?? "");
  return (
    <form
      role="search"
      className={className}
      onSubmit={(e) => {
        e.preventDefault();
        const term = q.trim().slice(0, 100);
        router.push(term ? `${publicRoutePath.products}?q=${encodeURIComponent(term)}` : publicRoutePath.products);
      }}
    >
      <div className="relative">
        <Search className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted-foreground" />
        <Input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search products" aria-label="Search products" className="h-9 rounded-full bg-muted/60 pl-9" maxLength={100} />
      </div>
    </form>
  );
}
