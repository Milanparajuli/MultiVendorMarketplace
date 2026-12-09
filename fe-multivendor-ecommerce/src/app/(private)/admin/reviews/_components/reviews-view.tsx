"use client";

import { EyeOff, Star } from "lucide-react";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { ReviewRow } from "@/components/reviews/review-row";
import { useReviewAction, useReviewList } from "@/components/reviews/use-review-list";
import { EmptyState } from "@/components/shared/empty-state";
import { ReasonDialog } from "@/components/shared/reason-dialog";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { Tabs, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { reviewAPI } from "@/lib/reviews/reviews";

/** Review moderation: take down what breaks the rules (with a reason the store sees), or put it back. */
export function ReviewsView() {
  const [status, setStatus] = useState("VISIBLE");
  const list = useReviewList(reviewAPI.getAll, {}, { status: status === "ALL" ? undefined : status });
  const hide = useReviewAction(reviewAPI.getAll.actionName, reviewAPI.hide, (v: { reviewId: string; reason: string }) => ({ pathParams: { reviewId: v.reviewId }, body: { reason: v.reason } }));
  const show = useReviewAction(reviewAPI.getAll.actionName, reviewAPI.show, (reviewId: string) => ({ pathParams: { reviewId } }));
  const rows = list.data?.pages.flatMap((p) => p.content) ?? [];
  return (
    <>
      <PageHeader title="Reviews" description="Reviews show as soon as a customer posts them. Hidden ones leave the product page and its rating." />
      <Tabs value={status} onValueChange={setStatus}>
        <TabsList>
          <TabsTrigger value="VISIBLE">Shown</TabsTrigger>
          <TabsTrigger value="HIDDEN">Hidden</TabsTrigger>
          <TabsTrigger value="ALL">All</TabsTrigger>
        </TabsList>
      </Tabs>
      {list.isLoading && <Skeleton className="h-40 rounded-2xl" />}
      {!list.isLoading && rows.length === 0 && <EmptyState icon={Star} title="No reviews here" />}
      {rows.length > 0 && (
        <ul className="divide-y overflow-hidden rounded-2xl border bg-card shadow-sm">
          {rows.map((r) => (
            <ReviewRow key={r.id} review={r} actions={
              r.status === "HIDDEN"
                ? <Button variant="ghost" size="sm" disabled={show.isPending} onClick={() => show.mutate(r.id)}>Show again</Button>
                : <ReasonDialog trigger={<Button variant="ghost" size="sm"><EyeOff /> Hide</Button>} title="Hide this review?"
                    description="It leaves the product page and no longer counts in the rating. The store sees your reason." confirmLabel="Hide" destructive
                    maxLength={300} placeholder="e.g. abusive language, not about the product" isPending={hide.isPending}
                    onSubmit={(reason) => hide.mutateAsync({ reviewId: r.id, reason })} />
            } />
          ))}
        </ul>
      )}
      {list.hasNextPage && <Button variant="outline" className="self-center" disabled={list.isFetchingNextPage} onClick={() => void list.fetchNextPage()}>Older</Button>}
    </>
  );
}
