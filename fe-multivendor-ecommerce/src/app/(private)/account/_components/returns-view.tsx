"use client";

import { Undo2 } from "lucide-react";
import { PageHeader } from "@/components/layout/page-header";
import { useMyReturns } from "@/components/returns/use-returns";
import { EmptyState } from "@/components/shared/empty-state";
import { Skeleton } from "@/components/ui/skeleton";
import { MyReturnList } from "./my-returns";

export function ReturnsView() {
  const returns = useMyReturns();
  return (
    <>
      <PageHeader title="Returns" description="Items you asked to send back. Start a return from the order, after delivery." />
      {returns.isLoading && <Skeleton className="h-40 rounded-2xl" />}
      {returns.data?.length === 0 && <EmptyState icon={Undo2} title="No returns" description="Open a delivered order to return an item while its return window is open." />}
      {(returns.data?.length ?? 0) > 0 && <MyReturnList rows={returns.data ?? []} showOrder />}
    </>
  );
}
