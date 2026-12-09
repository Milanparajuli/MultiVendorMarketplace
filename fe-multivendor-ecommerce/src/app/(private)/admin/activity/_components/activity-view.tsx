"use client";

import type { ColumnDef } from "@tanstack/react-table";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { DataTable } from "@/components/shared/data-table";
import { SearchInput } from "@/components/shared/search-input";
import { StatusBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { useDebounce } from "@/hooks/use-debounce";
import { formatDateTime } from "@/lib/utils";
import { EVENT_TYPE } from "../_constants/activity.constants";
import type { LoginEvent, LoginEventType } from "../_service/activity.api";
import { useLoginEvents } from "../_service/activity.query";

const columns: ColumnDef<LoginEvent, unknown>[] = [
  { header: "When", cell: ({ row }) => <span className="whitespace-nowrap">{formatDateTime(row.original.occurredAt)}</span> },
  { header: "Event", cell: ({ row }) => <StatusBadge value={row.original.eventType} map={EVENT_TYPE} /> },
  { header: "Detail", cell: ({ row }) => <span className="text-muted-foreground">{[row.original.method, row.original.reason].filter(Boolean).join(" · ") || "—"}</span> },
  { header: "Device", cell: ({ row }) => <span className="line-clamp-1 max-w-56 text-muted-foreground">{row.original.deviceName ?? row.original.platform ?? row.original.userAgent ?? "—"}</span> },
  { header: "Address", cell: ({ row }) => <span className="font-mono text-xs">{row.original.ipAddress ?? "—"}</span> },
];

/** Only a full address is sent as a filter (the API matches it exactly). */
const IP = /^[0-9A-Fa-f:.]{2,45}$/;

export function ActivityView() {
  const [type, setType] = useState("ALL");
  const [ip, setIp] = useState("");
  const debouncedIp = useDebounce(ip.trim());
  const events = useLoginEvents({ type: type === "ALL" ? undefined : (type as LoginEventType), ip: IP.test(debouncedIp) ? debouncedIp : undefined });
  const rows = events.data?.pages.flatMap((p) => p.content) ?? [];
  return (
    <>
      <PageHeader title="Sign-in activity" description="Sign-ins, failed attempts and sign-outs across every account, newest first." />
      <div className="flex flex-col gap-2 sm:flex-row">
        <SearchInput value={ip} onChange={setIp} placeholder="Filter by IP address" />
        <Select value={type} onValueChange={setType}>
          <SelectTrigger className="h-9 w-full bg-card sm:w-44" aria-label="Event"><SelectValue /></SelectTrigger>
          <SelectContent>
            <SelectItem value="ALL">All events</SelectItem>
            {Object.entries(EVENT_TYPE).map(([v, s]) => <SelectItem key={v} value={v}>{s.label}</SelectItem>)}
          </SelectContent>
        </Select>
      </div>
      <DataTable columns={columns} data={rows} isLoading={events.isLoading} emptyTitle="No sign-in activity" />
      {events.hasNextPage && (
        <Button variant="outline" className="self-center" disabled={events.isFetchingNextPage} onClick={() => void events.fetchNextPage()}>
          {events.isFetchingNextPage ? "Loading…" : "Load more"}
        </Button>
      )}
    </>
  );
}
