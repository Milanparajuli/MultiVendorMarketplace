"use client";

import { Undo2 } from "lucide-react";
import Link from "next/link";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { ReturnCard } from "@/components/returns/return-card";
import { ReturnStatusFilter } from "@/components/returns/return-status-filter";
import { useReturnAction, useReturnPages } from "@/components/returns/use-returns";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { EmptyState } from "@/components/shared/empty-state";
import { ReasonDialog } from "@/components/shared/reason-dialog";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { privateRoutePath } from "@/config/route-paths";
import { returnAPI } from "@/lib/returns/returns";
import { ReceivedDialog } from "./received-dialog";

export function SellerReturnsView({ vendorId }: { vendorId: string }) {
  const [status, setStatus] = useState("REQUESTED");
  const list = useReturnPages(returnAPI.getForVendor, { vendorId }, status === "all" ? undefined : status);
  const approve = useReturnAction(returnAPI.approve, (returnId: string) => ({ pathParams: { vendorId, returnId } }));
  const reject = useReturnAction(returnAPI.reject, (v: { returnId: string; note: string }) => ({ pathParams: { vendorId, returnId: v.returnId }, body: { note: v.note } }));
  const received = useReturnAction(returnAPI.received, (v: { returnId: string; resaleable: boolean }) => ({ pathParams: { vendorId, returnId: v.returnId }, body: { resaleable: v.resaleable } }));
  const rows = list.data?.pages.flatMap((p) => p.content) ?? [];
  return (
    <>
      <PageHeader title="Returns" description="Customers ask to send delivered items back. Approve or reject, then record what arrives."
        actions={<ReturnStatusFilter value={status} onChange={setStatus} />} />
      {list.isLoading && <Skeleton className="h-40 rounded-2xl" />}
      {!list.isLoading && rows.length === 0 && <EmptyState icon={Undo2} title="Nothing here" description={status === "REQUESTED" ? "No returns are waiting for you." : "No returns with this status."} />}
      {rows.length > 0 && (
        <ul className="divide-y overflow-hidden rounded-2xl border bg-card shadow-sm">
          {rows.map((r) => (
            <ReturnCard key={r.id} row={r}
              meta={<Link className="underline-offset-2 hover:underline" href={privateRoutePath.seller.order(vendorId, r.vendorOrderId)}>{r.vendorOrderNumber}</Link>}
              actions={
                r.status === "REQUESTED" ? (
                  <>
                    <ReasonDialog trigger={<Button variant="ghost" size="sm">Reject</Button>} title="Reject this return?" label="Why? The customer sees this."
                      description="The customer keeps the item and gets no refund for it." confirmLabel="Reject" destructive
                      isPending={reject.isPending} onSubmit={(note) => reject.mutateAsync({ returnId: r.id, note })} />
                    <ConfirmDialog trigger={<Button size="sm">Approve</Button>} title="Approve this return?"
                      description="The customer sends the item back. Record it as received when it arrives." confirmLabel="Approve" onConfirm={() => approve.mutate(r.id)} />
                  </>
                ) : r.status === "APPROVED" ? (
                  <ReceivedDialog row={r} isPending={received.isPending} onReceived={(resaleable) => received.mutateAsync({ returnId: r.id, resaleable })} />
                ) : null
              } />
          ))}
        </ul>
      )}
      {list.hasNextPage && <Button variant="outline" className="self-center" disabled={list.isFetchingNextPage} onClick={() => void list.fetchNextPage()}>More</Button>}
    </>
  );
}
