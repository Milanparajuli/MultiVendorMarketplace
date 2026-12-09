"use client";

import { Star } from "lucide-react";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { ReviewRow } from "@/components/reviews/review-row";
import { useReviewAction, useReviewList } from "@/components/reviews/use-review-list";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { EmptyState } from "@/components/shared/empty-state";
import { Button } from "@/components/ui/button";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import { reviewAPI } from "@/lib/reviews/reviews";
import { ReplyDialog } from "./reply-dialog";

export function SellerReviewsView({ vendorId }: { vendorId: string }) {
  const [rating, setRating] = useState<string>("all");
  const list = useReviewList(reviewAPI.getForVendor, { vendorId }, { rating: rating === "all" ? undefined : Number(rating) });
  const reply = useReviewAction(reviewAPI.getForVendor.actionName, reviewAPI.reply, (v: { reviewId: string; text: string }) => ({ pathParams: { vendorId, reviewId: v.reviewId }, body: { text: v.text } }));
  const removeReply = useReviewAction(reviewAPI.getForVendor.actionName, reviewAPI.removeReply, (reviewId: string) => ({ pathParams: { vendorId, reviewId } }));
  const rows = list.data?.pages.flatMap((p) => p.content) ?? [];
  return (
    <>
      <PageHeader title="Reviews" description="What customers who received your products say. A reply shows under the review for every shopper."
        actions={
          <Select value={rating} onValueChange={setRating}>
            <SelectTrigger className="w-36" aria-label="Rating"><SelectValue /></SelectTrigger>
            <SelectContent>
              <SelectItem value="all">All ratings</SelectItem>
              {[5, 4, 3, 2, 1].map((n) => <SelectItem key={n} value={String(n)}>{n} star{n > 1 ? "s" : ""}</SelectItem>)}
            </SelectContent>
          </Select>
        } />
      {list.isLoading && <Skeleton className="h-40 rounded-2xl" />}
      {!list.isLoading && rows.length === 0 && <EmptyState icon={Star} title="No reviews yet" description="Customers can review a product once it has been delivered to them." />}
      {rows.length > 0 && (
        <ul className="divide-y overflow-hidden rounded-2xl border bg-card shadow-sm">
          {rows.map((r) => (
            <ReviewRow key={r.id} review={r} actions={
              <>
                <ReplyDialog review={r} isPending={reply.isPending} onReply={(text) => reply.mutateAsync({ reviewId: r.id, text })} />
                {r.reply && <ConfirmDialog trigger={<Button variant="ghost" size="sm">Remove reply</Button>} title="Remove your reply?" description="The review stays; only your answer goes."
                  confirmLabel="Remove" destructive onConfirm={() => removeReply.mutate(r.id)} />}
              </>
            } />
          ))}
        </ul>
      )}
      {list.hasNextPage && <Button variant="outline" className="self-center" disabled={list.isFetchingNextPage} onClick={() => void list.fetchNextPage()}>Older</Button>}
    </>
  );
}
