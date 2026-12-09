"use client";

import { Loader2, Play, RotateCcw } from "lucide-react";
import { EmptyState } from "@/components/shared/empty-state";
import { StatusBadge } from "@/components/shared/status-badge";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { formatDateTime } from "@/lib/utils";
import { RUN_STATUS } from "../../jobs/_constants/job.constants";
import { marketplaceAPI } from "../_service/marketplace.api";
import { useMarketplaceJobAction, useMarketplaceJobs } from "../_service/marketplace-job.query";
import { PauseMarketplaceJobDialog, ScheduleJobDialog } from "./job-dialogs";

/** The background jobs as they run for this marketplace: run one now, pause it, or give it its own schedule. */
export function JobsPanel({ tenantId }: { tenantId: string }) {
  const jobs = useMarketplaceJobs(tenantId);
  const run = useMarketplaceJobAction(tenantId, marketplaceAPI.runJob);
  const resume = useMarketplaceJobAction(tenantId, marketplaceAPI.resumeJob);
  const clear = useMarketplaceJobAction(tenantId, marketplaceAPI.clearSchedule);
  if (jobs.isLoading) return <Skeleton className="h-48 rounded-2xl" />;
  if (!jobs.data?.length) return <EmptyState title="No jobs" description="Jobs appear once the marketplace is provisioned." />;
  return (
    <ul className="divide-y overflow-hidden rounded-2xl border bg-card shadow-sm">
      {jobs.data.map((j) => (
        <li key={j.key} className="grid gap-2 p-4 md:grid-cols-[minmax(0,1fr)_auto] md:items-center">
          <div className="min-w-0 space-y-1">
            <p className="flex flex-wrap items-center gap-2 font-mono text-sm font-medium">
              {j.key}
              {j.running && <Badge variant="secondary"><Loader2 className="animate-spin" /> Running</Badge>}
              {j.paused && <Badge variant="outline">{j.pausedEverywhere ? "Paused everywhere" : "Paused"}</Badge>}
              {j.failing && <Badge variant="destructive">Failing ×{j.consecutiveFailures}</Badge>}
              {j.lastOutcome && <StatusBadge value={j.lastOutcome} map={RUN_STATUS} />}
            </p>
            <p className="text-sm text-muted-foreground">{j.description}</p>
            <p className="text-xs text-muted-foreground">
              {j.schedule}{j.customSchedule ? " (own schedule)" : ""}
              {j.nextRunAt && !j.paused ? ` · next ${formatDateTime(j.nextRunAt)}` : ""}
              {j.lastFinishedAt ? ` · last ${formatDateTime(j.lastFinishedAt)}` : ""}
              {j.paused && j.pauseReason ? ` · ${j.pauseReason}` : ""}
              {j.pausedUntil ? ` until ${formatDateTime(j.pausedUntil)}` : ""}
            </p>
            {j.lastNote && <p className="text-xs text-muted-foreground">{j.lastNote}</p>}
          </div>
          <div className="flex flex-wrap gap-1 md:justify-end">
            <Button variant="ghost" size="sm" disabled={run.isPending || j.running} onClick={() => run.mutate({ jobKey: j.key })}><Play /> Run now</Button>
            {j.paused && !j.pausedEverywhere
              ? <Button variant="ghost" size="sm" disabled={resume.isPending} onClick={() => resume.mutate({ jobKey: j.key })}>Resume</Button>
              : !j.paused && <PauseMarketplaceJobDialog tenantId={tenantId} jobKey={j.key} />}
            <ScheduleJobDialog tenantId={tenantId} jobKey={j.key} schedule={j.schedule} />
            {j.customSchedule && <Button variant="ghost" size="sm" disabled={clear.isPending} onClick={() => clear.mutate({ jobKey: j.key })}><RotateCcw /> Default schedule</Button>}
          </div>
        </li>
      ))}
    </ul>
  );
}
