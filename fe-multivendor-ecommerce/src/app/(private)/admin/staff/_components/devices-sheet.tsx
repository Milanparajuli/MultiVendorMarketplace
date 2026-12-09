"use client";

import { Monitor } from "lucide-react";
import { EmptyState } from "@/components/shared/empty-state";
import { Badge } from "@/components/ui/badge";
import { Sheet, SheetContent, SheetDescription, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { Skeleton } from "@/components/ui/skeleton";
import { formatDateTime } from "@/lib/utils";
import type { Account } from "../_schema/staff.schema";
import { useAccountDevices } from "../_service/staff.query";

export function DevicesSheet({ account, onClose }: { account: Account | null; onClose: () => void }) {
  const devices = useAccountDevices(account?.id ?? null);
  return (
    <Sheet open={account !== null} onOpenChange={(open) => !open && onClose()}>
      <SheetContent className="w-full overflow-y-auto sm:max-w-md">
        <SheetHeader>
          <SheetTitle>{account?.fullName}</SheetTitle>
          <SheetDescription>{account?.email} · devices this account has signed in from</SheetDescription>
        </SheetHeader>
        <div className="grid gap-3 px-4 pb-6">
          {devices.isLoading && [0, 1].map((i) => <Skeleton key={i} className="h-24 rounded-xl" />)}
          {devices.data?.length === 0 && <EmptyState icon={Monitor} title="No devices yet" />}
          {devices.data?.map((d) => (
            <div key={d.id} className="space-y-1 rounded-xl border p-3 text-sm">
              <div className="flex items-center justify-between gap-2">
                <p className="font-medium">{d.name ?? d.platform ?? "Unknown device"}</p>
                <Badge variant="secondary" className="rounded-full">{d.signedIn ? "Signed in" : "Signed out"}</Badge>
              </div>
              {d.userAgent && <p className="line-clamp-2 text-xs text-muted-foreground">{d.userAgent}</p>}
              <p className="text-xs text-muted-foreground">
                Last seen {formatDateTime(d.lastSeenAt)}{d.lastIp ? ` from ${d.lastIp}` : ""}
              </p>
            </div>
          ))}
        </div>
      </SheetContent>
    </Sheet>
  );
}
