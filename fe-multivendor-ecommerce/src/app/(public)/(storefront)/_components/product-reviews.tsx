"use client";

import { MessageSquareReply, Star } from "lucide-react";
import { useState } from "react";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { Stars } from "@/components/shared/stars";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import type { Review } from "@/lib/reviews/reviews";
import { cn, formatDate } from "@/lib/utils";
import { useAuth } from "@/providers/auth-context";
import { deleteReview, useMyReview, useProductReviews, useReviewMutation } from "../_service/review.query";
import { ReviewDialog } from "./review-dialog";

function ReviewItem({ review, mine }: { review: Review; mine?: React.ReactNode }) {
  return (
    <li className="space-y-2 py-5">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <Stars value={review.rating} />
        {review.title && <p className="font-medium">{review.title}</p>}
      </div>
      {review.body && <p className="text-sm whitespace-pre-line">{review.body}</p>}
      <p className="text-xs text-muted-foreground">
        {review.reviewerName} · verified purchase · {formatDate(review.createdAt)}{review.updatedAt !== review.createdAt ? " (edited)" : ""}
      </p>
      {review.reply && (
        <div className="ml-4 flex gap-2 rounded-xl bg-muted/60 p-3 text-sm">
          <MessageSquareReply className="mt-0.5 size-4 shrink-0 text-muted-foreground" />
          <div><p className="text-xs font-medium text-muted-foreground">Reply from the store</p><p className="whitespace-pre-line">{review.reply}</p></div>
        </div>
      )}
      {mine}
    </li>
  );
}

/** The rating summary, star filter, the shopper's own review or the way to write one, and the list. */
export function ProductReviewsSection({ productId, productTitle }: { productId: string; productTitle: string }) {
  const { status } = useAuth();
  const [rating, setRating] = useState<number | undefined>();
  const list = useProductReviews(productId, rating);
  const mine = useMyReview(productId);
  const remove = useReviewMutation(productId, deleteReview(productId));
  const summary = list.data?.pages[0]?.summary;
  const reviews = (list.data?.pages.flatMap((p) => p.reviews.content) ?? []).filter((r) => r.id !== mine.data?.review?.id);
  const my = mine.data?.review;

  return (
    <section id="reviews" className="scroll-mt-24 space-y-5 border-t pt-8">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <h2 className="text-xl font-semibold tracking-tight">Reviews</h2>
        {mine.data?.canReview && !my && (
          <ReviewDialog productId={productId} productTitle={productTitle} review={null} trigger={<Button>Write a review</Button>} />
        )}
      </div>
      {!summary ? <Skeleton className="h-32 rounded-2xl" /> : summary.count === 0 ? (
        <p className="text-sm text-muted-foreground">
          No reviews yet. {status === "authenticated" && !mine.data?.canReview ? "You can review it once it has been delivered to you." : "Reviews come from shoppers who received it."}
        </p>
      ) : (
        <div className="grid gap-6 md:grid-cols-[16rem_1fr]">
          <div className="space-y-3">
            <div className="flex items-center gap-3">
              <p className="text-4xl font-semibold tabular-nums">{summary.average?.toFixed(1)}</p>
              <div><Stars value={summary.average ?? 0} /><p className="text-xs text-muted-foreground">{summary.count} review{summary.count === 1 ? "" : "s"}</p></div>
            </div>
            <ul className="space-y-1">
              {[5, 4, 3, 2, 1].map((n) => {
                const c = summary.counts[String(n)] ?? 0;
                return (
                  <li key={n}>
                    <button type="button" disabled={c === 0} onClick={() => setRating(rating === n ? undefined : n)} aria-pressed={rating === n}
                      className={cn("flex w-full items-center gap-2 rounded-md px-1 py-0.5 text-xs disabled:opacity-50", rating === n && "bg-muted font-medium")}>
                      <span className="flex w-6 items-center gap-0.5">{n}<Star className="size-3" fill="currentColor" strokeWidth={0} /></span>
                      <span className="h-2 flex-1 overflow-hidden rounded-full bg-muted">
                        <span className="block h-full rounded-full bg-amber-500" style={{ width: `${(c / summary.count) * 100}%` }} />
                      </span>
                      <span className="w-6 text-right tabular-nums text-muted-foreground">{c}</span>
                    </button>
                  </li>
                );
              })}
            </ul>
            {rating && <Button variant="link" size="sm" className="px-0" onClick={() => setRating(undefined)}>Show all ratings</Button>}
          </div>
          <ul className="divide-y">
            {my && !rating && (
              <ReviewItem review={my} mine={
                <div className="flex gap-1">
                  <ReviewDialog productId={productId} productTitle={productTitle} review={my} trigger={<Button variant="ghost" size="sm">Edit your review</Button>} />
                  <ConfirmDialog trigger={<Button variant="ghost" size="sm">Delete</Button>} title="Delete your review?" description="It is removed from the product page."
                    confirmLabel="Delete" destructive onConfirm={() => remove.mutate(undefined)} />
                  {my.status === "HIDDEN" && <p className="self-center text-xs text-muted-foreground">Hidden by the marketplace: {my.hiddenReason}</p>}
                </div>
              } />
            )}
            {reviews.map((r) => <ReviewItem key={r.id} review={r} />)}
            {list.hasNextPage && <li className="pt-4"><Button variant="outline" disabled={list.isFetchingNextPage} onClick={() => void list.fetchNextPage()}>More reviews</Button></li>}
          </ul>
        </div>
      )}
    </section>
  );
}
