"use client";

import { AlertTriangle, Play } from "lucide-react";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { ErrorState } from "@/components/shared/error-state";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { formatDuration } from "@/lib/utils";
import { usePlatformJobs } from "../../_service/platform.query";
import { useResumeJob } from "../_service/job.query";
import { PauseJobDialog } from "./pause-job-dialog";

/** A schedule is an ISO interval ("PT5M") or a 6-field cron. */
const describeSchedule = (schedule: string) => (schedule.startsWith("P") ? `Every ${formatDuration(schedule)}` : `Cron ${schedule}`);

export function JobsList() {
  const { data, isLoading, refetch } = usePlatformJobs();
  const resume = useResumeJob();
  if (isLoading) return <Skeleton className="h-64 rounded-2xl" />;
  if (!data) return <ErrorState onRetry={() => void refetch()} />;
  return (
    <ul className="divide-y rounded-2xl border bg-card shadow-sm">
      {data.map((job) => (
        <li key={job.key} className="flex flex-col gap-3 p-4 md:flex-row md:items-center md:justify-between md:px-5">
          <div className="min-w-0 space-y-1">
            <div className="flex flex-wrap items-center gap-2">
              <p className="font-mono text-sm font-medium">{job.key}</p>
              {job.pausedEverywhere && <Badge variant="secondary" className="rounded-full bg-amber-500/10 text-amber-700 dark:text-amber-400">Paused</Badge>}
              {job.marketplacesFailing > 0 && (
                <Badge variant="secondary" className="rounded-full bg-destructive/10 text-destructive">
                  <AlertTriangle /> Failing in {job.marketplacesFailing}
                </Badge>
              )}
            </div>
            <p className="text-sm text-muted-foreground">{job.description}</p>
            <p className="text-xs text-muted-foreground">
              {job.service} · {describeSchedule(job.defaultSchedule)}
              {job.pausedEverywhere && job.pauseReason && ` · paused: ${job.pauseReason}`}
            </p>
          </div>
          <div className="shrink-0">
            {job.pausedEverywhere ? (
              <ConfirmDialog
                trigger={<Button size="sm" disabled={resume.isPending}><Play /> Resume</Button>}
                title={`Resume ${job.key}?`}
                description="It runs again on its schedule in every marketplace, except where it is paused for that marketplace alone."
                confirmLabel="Resume"
                onConfirm={() => resume.mutate(job.key)}
              />
            ) : (
              <PauseJobDialog jobKey={job.key} />
            )}
          </div>
        </li>
      ))}
    </ul>
  );
}
