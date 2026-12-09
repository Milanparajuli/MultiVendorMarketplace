"use client";

import { ChevronRight, Plus } from "lucide-react";
import Link from "next/link";
import { PageHeader } from "@/components/layout/page-header";
import { ErrorState } from "@/components/shared/error-state";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { StatusBadge } from "@/components/shared/status-badge";
import { STORE_STATUS } from "@/components/shared/store-status";
import { Button } from "@/components/ui/button";
import { privateRoutePath } from "@/config/route-paths";
import { useMemberships } from "../_service/seller.query";

export function StorePickerView() {
  const mine = useMemberships();
  if (mine.isLoading) return <PageSkeleton />;
  if (!mine.data) return <ErrorState onRetry={() => void mine.refetch()} />;
  return (
    <>
      <PageHeader title="Your stores" description="Choose a store to manage." actions={<Button variant="outline" asChild><Link href={privateRoutePath.seller.apply}><Plus /> Open another store</Link></Button>} />
      <ul className="divide-y overflow-hidden rounded-2xl border bg-card shadow-sm">
        {mine.data.map((m) => (
          <li key={m.vendorId}>
            <Link href={privateRoutePath.seller.overview(m.vendorId)} className="flex items-center gap-3 p-4 transition-colors hover:bg-muted/50">
              <div className="min-w-0 flex-1">
                <p className="truncate font-medium">{m.displayName ?? m.businessName}</p>
                <p className="text-xs text-muted-foreground">{m.role === "OWNER" ? "Owner" : "Staff"}</p>
              </div>
              <StatusBadge value={m.status} map={STORE_STATUS} />
              <ChevronRight className="size-4 text-muted-foreground" />
            </Link>
          </li>
        ))}
      </ul>
    </>
  );
}
