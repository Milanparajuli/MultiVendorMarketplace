"use client";

import { Check, Store } from "lucide-react";
import { useState } from "react";
import { SearchInput } from "@/components/shared/search-input";
import { Skeleton } from "@/components/ui/skeleton";
import { useDebounce } from "@/hooks/use-debounce";
import { cn } from "@/lib/utils";
import type { StoreSummary } from "../_schema/admin-shared.schema";
import { useStores } from "../_service/admin-shared.query";

/** Search the marketplace's active stores and pick one. */
export function StorePicker({ value, onChange }: { value: StoreSummary | null; onChange: (store: StoreSummary | null) => void }) {
  const [search, setSearch] = useState("");
  const q = useDebounce(search.trim());
  const stores = useStores({ q: q || undefined, status: "ACTIVE", page: 0, size: 6 });
  return (
    <div className="grid gap-2">
      <SearchInput value={search} onChange={setSearch} placeholder="Search stores" className="sm:w-full" />
      <ul className="max-h-52 divide-y overflow-y-auto rounded-xl border">
        {stores.isLoading && <li className="p-3"><Skeleton className="h-8" /></li>}
        {stores.data?.content.length === 0 && <li className="p-3 text-sm text-muted-foreground">No active store matches.</li>}
        {stores.data?.content.map((s) => (
          <li key={s.id}>
            <button
              type="button"
              onClick={() => onChange(value?.id === s.id ? null : s)}
              className={cn("flex w-full items-center gap-3 px-3 py-2 text-left text-sm hover:bg-muted", value?.id === s.id && "bg-primary/5")}
            >
              <Store className="size-4 shrink-0 text-muted-foreground" />
              <span className="min-w-0 flex-1">
                <span className="block truncate font-medium">{s.businessName}</span>
                <span className="block truncate text-xs text-muted-foreground">{s.contactEmail}</span>
              </span>
              {value?.id === s.id && <Check className="size-4 text-primary" />}
            </button>
          </li>
        ))}
      </ul>
    </div>
  );
}
