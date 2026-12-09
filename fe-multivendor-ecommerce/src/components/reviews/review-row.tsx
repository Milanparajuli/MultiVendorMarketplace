import Link from "next/link";
import { StatusBadge, type StatusStyle } from "@/components/shared/status-badge";
import { Stars } from "@/components/shared/stars";
import { publicRoutePath } from "@/config/route-paths";
import type { Review } from "@/lib/reviews/reviews";
import { formatDate } from "@/lib/utils";

export const REVIEW_STATUS: Record<"VISIBLE" | "HIDDEN", StatusStyle> = {
  VISIBLE: { label: "Shown", tone: "success" },
  HIDDEN: { label: "Hidden", tone: "neutral" },
};

/** A review in the back office (store or staff): product, stars, text, reply, and the given actions. */
export function ReviewRow({ review, actions, children }: { review: Review; actions?: React.ReactNode; children?: React.ReactNode }) {
  return (
    <li className="space-y-2 p-4">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div className="min-w-0 space-y-1">
          <Link href={publicRoutePath.product(review.productSlug)} target="_blank" className="line-clamp-1 text-sm font-medium hover:underline">{review.productTitle}</Link>
          <div className="flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
            <Stars value={review.rating} className="text-sm" />
            <span>{review.reviewerName} · {formatDate(review.createdAt)}</span>
            {review.status && <StatusBadge value={review.status} map={REVIEW_STATUS} />}
          </div>
        </div>
        {actions && <div className="flex gap-1">{actions}</div>}
      </div>
      {review.title && <p className="font-medium">{review.title}</p>}
      {review.body && <p className="text-sm whitespace-pre-line">{review.body}</p>}
      {review.hiddenReason && <p className="text-xs text-muted-foreground">Hidden: {review.hiddenReason}</p>}
      {review.reply && (
        <div className="rounded-xl bg-muted/60 p-3 text-sm">
          <p className="text-xs font-medium text-muted-foreground">Store reply{review.repliedAt ? ` · ${formatDate(review.repliedAt)}` : ""}</p>
          <p className="whitespace-pre-line">{review.reply}</p>
        </div>
      )}
      {children}
    </li>
  );
}
