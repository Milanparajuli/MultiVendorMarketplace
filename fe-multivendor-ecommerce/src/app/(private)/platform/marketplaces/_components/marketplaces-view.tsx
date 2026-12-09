"use client";

import { Plus } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { DataTable } from "@/components/shared/data-table";
import { SearchInput } from "@/components/shared/search-input";
import { Button } from "@/components/ui/button";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { privateRoutePath } from "@/config/route-paths";
import { useDebounce } from "@/hooks/use-debounce";
import type { TenantStatus } from "../../_schema/platform.schema";
import { STATUS_FILTER_OPTIONS } from "../_constants/marketplace.constants";
import { useTenants } from "../_service/marketplace.query";
import { marketplaceColumns } from "./marketplace-columns";

export function MarketplacesView() {
  const router = useRouter();
  const [search, setSearch] = useState("");
  const [status, setStatus] = useState("ALL");
  const [page, setPage] = useState(0);
  const q = useDebounce(search.trim());
  const { data, isLoading } = useTenants({ q: q || undefined, status: status === "ALL" ? undefined : (status as TenantStatus), page, size: 20 });

  const newButton = (
    <Button asChild>
      <Link href={privateRoutePath.platform.newMarketplace}>
        <Plus /> New marketplace
      </Link>
    </Button>
  );

  return (
    <>
      <PageHeader title="Marketplaces" description="Every marketplace on the platform, its plan and its state." actions={newButton} />
      <div className="flex flex-col gap-2 sm:flex-row">
        <SearchInput value={search} onChange={(v) => { setSearch(v); setPage(0); }} placeholder="Search name, address or email" />
        <Select value={status} onValueChange={(v) => { setStatus(v); setPage(0); }}>
          <SelectTrigger className="h-9 w-full bg-card sm:w-44" aria-label="Status">
            <SelectValue />
          </SelectTrigger>
          <SelectContent>
            {STATUS_FILTER_OPTIONS.map((o) => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}
          </SelectContent>
        </Select>
      </div>
      <DataTable
        columns={marketplaceColumns}
        data={data?.content ?? []}
        isLoading={isLoading}
        page={data}
        onPageChange={setPage}
        onRowClick={(row) => router.push(privateRoutePath.platform.marketplace(row.id))}
        emptyTitle={q || status !== "ALL" ? "No marketplace matches" : "No marketplaces yet"}
        emptyDescription={q || status !== "ALL" ? "Try another search or status." : "Create the first one: it is ready to sell within seconds."}
        emptyAction={!q && status === "ALL" ? newButton : undefined}
      />
    </>
  );
}

