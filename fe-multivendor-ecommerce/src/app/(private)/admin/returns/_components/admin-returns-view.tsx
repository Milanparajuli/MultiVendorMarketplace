"use client";

import { Undo2 } from "lucide-react";
import Link from "next/link";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { ReturnCard } from "@/components/returns/return-card";
import { ReturnStatusFilter } from "@/components/returns/return-status-filter";
import { useReturnPages } from "@/components/returns/use-returns";
import { EmptyState } from "@/components/shared/empty-state";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { privateRoutePath } from "@/config/route-paths";
import { returnAPI } from "@/lib/returns/returns";

/** Every store's returns. A received one leaves a refund due on its order, which finance pays from the order's payments. */
export function AdminReturnsView() {
  const [status, setStatus] = useState("all");
  const list = useReturnPages(returnAPI.getAll, {}, status === "all" ? undefined : status);
  const rows = list.data?.pages.flatMap((p) => p.content) ?? [];
  return (
    <>
      <PageHeader title="Returns" description="Returns across all stores. When a store records one as received, the order shows a refund due; pay it from the order's payments."
        actions={<ReturnStatusFilter value={status} onChange={setStatus} />} />
      {list.isLoading && <Skeleton className="h-40 rounded-2xl" />}
      {!list.isLoading && rows.length === 0 && <EmptyState icon={Undo2} title="No returns" description="Nothing with this status." />}
      {rows.length > 0 && (
        <ul className="divide-y overflow-hidden rounded-2xl border bg-card shadow-sm">
          {rows.map((r) => (
            <ReturnCard key={r.id} row={r}
              meta={<>{r.vendorName} · <Link className="underline-offset-2 hover:underline" href={privateRoutePath.admin.order(r.customerOrderId)}>{r.customerOrderNumber}</Link></>} />
          ))}
        </ul>
      )}
      {list.hasNextPage && <Button variant="outline" className="self-center" disabled={list.isFetchingNextPage} onClick={() => void list.fetchNextPage()}>More</Button>}
    </>
  );
}
