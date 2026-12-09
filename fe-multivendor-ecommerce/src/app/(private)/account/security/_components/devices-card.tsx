"use client";

import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Laptop, Smartphone } from "lucide-react";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { apiRequest } from "@/lib/api-request";
import { LOGIN_EVENT } from "@/components/shared/login-event";
import { formatDateTime } from "@/lib/utils";
import { type Device, type LoginEvent, securityAPI } from "../_service/security.api";


export function DevicesCard() {
  const queryClient = useQueryClient();
  const devices = useQuery({ queryKey: [securityAPI.getDevices.actionName], queryFn: () => apiRequest<Device[]>({ apiDetails: securityAPI.getDevices }), select: (r) => r.data });
  const signOut = useMutation({
    mutationFn: (id: string) => apiRequest({ apiDetails: securityAPI.signOutDevice, pathParams: { id } }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [securityAPI.getDevices.actionName] }),
  });
  const history = useInfiniteQuery({
    queryKey: [securityAPI.getHistory.actionName],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => apiRequest<CursorPage<LoginEvent>>({ apiDetails: securityAPI.getHistory, params: { cursor: pageParam, size: 10 } }).then((r) => r.data),
    getNextPageParam: (last) => (last.hasMore ? (last.nextCursor ?? undefined) : undefined),
  });
  const events = history.data?.pages.flatMap((p) => p.content) ?? [];
  return (
    <section className="grid gap-5 rounded-2xl border bg-card p-5 shadow-sm">
      <div>
        <h2 className="font-medium">Devices</h2>
        <p className="text-sm text-muted-foreground">Where your account is signed in. Sign out one you do not recognise, then change your password.</p>
      </div>
      {devices.isLoading && <Skeleton className="h-24" />}
      <ul className="divide-y">
        {devices.data?.map((d) => {
          const Icon = d.platform === "web" ? Laptop : Smartphone;
          return (
            <li key={d.id} className="flex items-center gap-3 py-3">
              <Icon className="size-5 shrink-0 text-muted-foreground" />
              <div className="min-w-0 flex-1">
                <p className="truncate text-sm font-medium">{d.name ?? d.platform ?? "Unknown device"} {d.current && <Badge variant="secondary" className="ml-1">This device</Badge>}</p>
                <p className="text-xs text-muted-foreground">Last active {formatDateTime(d.lastSeenAt)}{d.lastIp ? ` · ${d.lastIp}` : ""}</p>
              </div>
              {d.signedIn && !d.current && (
                <ConfirmDialog trigger={<Button variant="ghost" size="sm">Sign out</Button>} title="Sign out this device?" description="Every session on it ends at once."
                  confirmLabel="Sign out" destructive onConfirm={() => signOut.mutate(d.id)} />
              )}
            </li>
          );
        })}
      </ul>
      <div className="border-t pt-4">
        <h3 className="mb-2 text-sm font-medium">Recent activity</h3>
        <ul className="space-y-1.5 text-sm">
          {events.map((e) => (
            <li key={e.id} className="flex justify-between gap-3">
              <span className={e.eventType === "SIGN_IN_FAILED" ? "text-destructive" : undefined}>{LOGIN_EVENT[e.eventType as keyof typeof LOGIN_EVENT]?.label ?? e.eventType}{e.deviceName ? ` · ${e.deviceName}` : ""}</span>
              <span className="shrink-0 text-xs text-muted-foreground">{formatDateTime(e.occurredAt)}</span>
            </li>
          ))}
        </ul>
        {history.hasNextPage && <Button variant="link" size="sm" className="px-0" onClick={() => void history.fetchNextPage()}>Show more</Button>}
      </div>
    </section>
  );
}
