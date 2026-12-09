"use client";

import type { ColumnDef } from "@tanstack/react-table";
import { useState } from "react";
import { DataTable } from "@/components/shared/data-table";
import { StatusBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { formatDateTime, formatNumber } from "@/lib/utils";
import { RUN_STATUS } from "../_constants/job.constants";
import type { JobRun, JobRunStatus } from "../_schema/job.schema";
import { useJobRuns } from "../_service/job.query";

const columns: ColumnDef<JobRun, unknown>[] = [
  { header: "Job", cell: ({ row }) => <span className="font-mono text-xs">{row.original.jobKey}</span> },
  { header: "Marketplace", cell: ({ row }) => row.original.slug },
  { header: "Status", cell: ({ row }) => <StatusBadge value={row.original.status} map={RUN_STATUS} /> },
  { header: "Items", cell: ({ row }) => `${formatNumber(row.original.processed)}${row.original.more ? "+" : ""}` },
  { header: "Started", cell: ({ row }) => <span className="whitespace-nowrap text-muted-foreground">{formatDateTime(row.original.startedAt)}</span> },
  { header: "Took", cell: ({ row }) => (row.original.millis === null ? "—" : `${formatNumber(row.original.millis)} ms`) },
  { header: "Note", cell: ({ row }) => <span className="line-clamp-2 max-w-xs text-xs text-muted-foreground">{row.original.note ?? ""}</span> },
];

export function JobRunsTable() {
  const [status, setStatus] = useState("ALL");
  const runs = useJobRuns({ status: status === "ALL" ? undefined : (status as JobRunStatus) });
  const rows = runs.data?.pages.flatMap((p) => p.content) ?? [];
  return (
    <div className="grid gap-3">
      <div className="flex items-center justify-between gap-2">
        <h2 className="font-medium">Recent runs</h2>
        <Select value={status} onValueChange={setStatus}>
          <SelectTrigger className="h-9 w-44 bg-card" aria-label="Run status"><SelectValue /></SelectTrigger>
          <SelectContent>
            <SelectItem value="ALL">All runs</SelectItem>
            {Object.entries(RUN_STATUS).map(([value, s]) => <SelectItem key={value} value={value}>{s.label}</SelectItem>)}
          </SelectContent>
        </Select>
      </div>
      <DataTable columns={columns} data={rows} isLoading={runs.isLoading} emptyTitle="No runs yet" />
      {runs.hasNextPage && (
        <Button variant="outline" className="justify-self-center" disabled={runs.isFetchingNextPage} onClick={() => void runs.fetchNextPage()}>
          {runs.isFetchingNextPage ? "Loading…" : "Load more"}
        </Button>
      )}
    </div>
  );
}
