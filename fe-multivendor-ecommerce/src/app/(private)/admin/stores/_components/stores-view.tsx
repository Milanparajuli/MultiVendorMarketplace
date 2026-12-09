"use client";

import type { ColumnDef } from "@tanstack/react-table";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { DataTable } from "@/components/shared/data-table";
import { SearchInput } from "@/components/shared/search-input";
import { StatusBadge } from "@/components/shared/status-badge";
import { Tabs, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { privateRoutePath } from "@/config/route-paths";
import { useDebounce } from "@/hooks/use-debounce";
import { formatDate, formatDateTime } from "@/lib/utils";
import type { StoreStatus, StoreSummary } from "../../_schema/admin-shared.schema";
import { useStores } from "../../_service/admin-shared.query";
import { STORE_STATUS, STORE_TABS } from "../_constants/store.constants";

const columns: ColumnDef<StoreSummary, unknown>[] = [
  {
    header: "Store",
    cell: ({ row }) => (
      <div className="min-w-0">
        <p className="truncate font-medium">{row.original.businessName}</p>
        <p className="truncate text-xs text-muted-foreground">{row.original.ownerName} · {row.original.contactEmail}</p>
      </div>
    ),
  },
  { header: "Status", cell: ({ row }) => <StatusBadge value={row.original.status} map={STORE_STATUS} /> },
  { header: "Submitted", cell: ({ row }) => <span className="whitespace-nowrap text-muted-foreground">{row.original.submittedAt ? formatDateTime(row.original.submittedAt) : "—"}</span> },
  { header: "Since", cell: ({ row }) => <span className="whitespace-nowrap text-muted-foreground">{formatDate(row.original.createdAt)}</span> },
];

export function StoresView() {
  const router = useRouter();
  const [status, setStatus] = useState<StoreStatus>("PENDING_REVIEW");
  const [search, setSearch] = useState("");
  const [page, setPage] = useState(0);
  const q = useDebounce(search.trim());
  const stores = useStores({ status, q: q || undefined, page, size: 20 });
  return (
    <>
      <PageHeader title="Stores" description="Businesses selling on the marketplace, and applications to join." />
      <div className="flex flex-col justify-between gap-2 md:flex-row">
        <Tabs value={status} onValueChange={(v) => { setStatus(v as StoreStatus); setPage(0); }}>
          <TabsList className="flex-wrap">
            {STORE_TABS.map((s) => <TabsTrigger key={s} value={s}>{s === "PENDING_REVIEW" ? "Applications" : STORE_STATUS[s].label}</TabsTrigger>)}
          </TabsList>
        </Tabs>
        <SearchInput value={search} onChange={(v) => { setSearch(v); setPage(0); }} placeholder="Search name or email" />
      </div>
      <DataTable
        columns={columns}
        data={stores.data?.content ?? []}
        isLoading={stores.isLoading}
        page={stores.data}
        onPageChange={setPage}
        onRowClick={(s) => router.push(privateRoutePath.admin.store(s.id))}
        emptyTitle={status === "PENDING_REVIEW" ? "No applications waiting" : "No stores here"}
      />
    </>
  );
}
