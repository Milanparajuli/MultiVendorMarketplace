"use client";

import { Bell } from "lucide-react";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { Skeleton } from "@/components/ui/skeleton";
import { cn, formatDateTime } from "@/lib/utils";
import type { NotificationRow } from "../_service/notification.api";
import { useLatestNotifications, useMarkAllRead, useMarkRead, useUnreadCount } from "../_service/notification.query";

/** Only links inside this app are followed; anything else stays unclickable. */
const safeLink = (link: string | null) => (link && link.startsWith("/") && !link.startsWith("//") ? link : null);

export function NotificationBell() {
  const router = useRouter();
  const [open, setOpen] = useState(false);
  const unread = useUnreadCount();
  const latest = useLatestNotifications(open);
  const markRead = useMarkRead();
  const markAll = useMarkAllRead();
  const count = unread.data ?? 0;

  const openOne = (n: NotificationRow) => {
    if (!n.readAt) markRead.mutate(n.id);
    const link = safeLink(n.link);
    if (link) {
      setOpen(false);
      router.push(link);
    }
  };

  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild>
        <Button variant="ghost" size="icon" className="relative" aria-label={count ? `Notifications, ${count} unread` : "Notifications"}>
          <Bell className="size-4" />
          {count > 0 && (
            <span className="absolute top-1 right-1 flex min-w-4 items-center justify-center rounded-full bg-primary px-1 text-[10px] leading-4 font-medium text-primary-foreground">
              {count > 99 ? "99+" : count}
            </span>
          )}
        </Button>
      </PopoverTrigger>
      <PopoverContent align="end" className="w-80 p-0">
        <div className="flex items-center justify-between border-b px-4 py-3">
          <p className="text-sm font-medium">Notifications</p>
          {count > 0 && (
            <Button variant="link" size="xs" className="h-auto p-0" disabled={markAll.isPending} onClick={() => markAll.mutate()}>Mark all read</Button>
          )}
        </div>
        <div className="max-h-96 overflow-y-auto">
          {latest.isLoading && <div className="space-y-2 p-4">{[0, 1, 2].map((i) => <Skeleton key={i} className="h-12" />)}</div>}
          {latest.data?.length === 0 && <p className="p-6 text-center text-sm text-muted-foreground">You are all caught up.</p>}
          <ul className="divide-y">
            {latest.data?.map((n) => (
              <li key={n.id}>
                <button type="button" onClick={() => openOne(n)} className={cn("flex w-full gap-3 px-4 py-3 text-left hover:bg-muted", !n.readAt && "bg-primary/5")}>
                  <span className={cn("mt-1.5 size-2 shrink-0 rounded-full", n.readAt ? "bg-transparent" : "bg-primary")} />
                  <span className="min-w-0 space-y-0.5">
                    <span className="block text-sm font-medium">{n.title}</span>
                    <span className="line-clamp-2 block text-xs text-muted-foreground">{n.body}</span>
                    <span className="block text-[11px] text-muted-foreground">{formatDateTime(n.createdAt)}</span>
                  </span>
                </button>
              </li>
            ))}
          </ul>
        </div>
      </PopoverContent>
    </Popover>
  );
}
