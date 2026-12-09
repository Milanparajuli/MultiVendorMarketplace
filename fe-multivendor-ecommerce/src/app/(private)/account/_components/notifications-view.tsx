"use client";

import { useInfiniteQuery } from "@tanstack/react-query";
import { Bell } from "lucide-react";
import { useRouter } from "next/navigation";
import { PageHeader } from "@/components/layout/page-header";
import { EmptyState } from "@/components/shared/empty-state";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { apiRequest } from "@/lib/api-request";
import { cn, formatDateTime } from "@/lib/utils";
import { notificationAPI, type NotificationRow } from "../../_service/notification.api";
import { useMarkAllRead, useMarkRead } from "../../_service/notification.query";

/** Same-site paths only: a notification's link is never followed off this site. */
const safeLink = (link: string | null) => (link && link.startsWith("/") && !link.startsWith("//") ? link : null);

export function NotificationsView() {
  const router = useRouter();
  const list = useInfiniteQuery({
    queryKey: [notificationAPI.getNotifications.actionName, "all"],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => apiRequest<CursorPage<NotificationRow>>({ apiDetails: notificationAPI.getNotifications, params: { cursor: pageParam, size: 30 } }).then((r) => r.data),
    getNextPageParam: (last) => (last.hasMore ? (last.nextCursor ?? undefined) : undefined),
  });
  const markRead = useMarkRead();
  const markAll = useMarkAllRead();
  const rows = list.data?.pages.flatMap((p) => p.content) ?? [];
  const open = (n: NotificationRow) => {
    if (!n.readAt) markRead.mutate(n.id);
    const link = safeLink(n.link);
    if (link) router.push(link);
  };
  return (
    <>
      <PageHeader title="Notifications" actions={rows.some((n) => !n.readAt) && <Button variant="outline" size="sm" onClick={() => markAll.mutate()}>Mark all read</Button>} />
      {list.isLoading && <Skeleton className="h-40 rounded-2xl" />}
      {!list.isLoading && rows.length === 0 && <EmptyState icon={Bell} title="Nothing yet" description="Order and account updates appear here." />}
      {rows.length > 0 && (
        <ul className="divide-y overflow-hidden rounded-2xl border bg-card shadow-sm">
          {rows.map((n) => (
            <li key={n.id}>
              <button type="button" onClick={() => open(n)} className={cn("flex w-full gap-3 p-4 text-left transition-colors hover:bg-muted/50", !n.readAt && "bg-primary/5")}>
                <span className={cn("mt-1.5 size-2 shrink-0 rounded-full", n.readAt ? "bg-transparent" : "bg-primary")} aria-hidden />
                <span className="min-w-0 flex-1">
                  <span className="block text-sm font-medium">{n.title}</span>
                  <span className="block text-sm whitespace-pre-line text-muted-foreground">{n.body}</span>
                  <span className="mt-1 block text-xs text-muted-foreground">{formatDateTime(n.createdAt)}</span>
                </span>
              </button>
            </li>
          ))}
        </ul>
      )}
      {list.hasNextPage && <Button variant="outline" className="self-center" disabled={list.isFetchingNextPage} onClick={() => void list.fetchNextPage()}>Older</Button>}
    </>
  );
}
