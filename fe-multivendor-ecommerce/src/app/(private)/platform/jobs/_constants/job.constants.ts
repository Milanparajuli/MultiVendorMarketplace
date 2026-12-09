import type { StatusStyle } from "@/components/shared/status-badge";
import type { JobRunStatus } from "../_schema/job.schema";

export const RUN_STATUS: Record<JobRunStatus, StatusStyle> = {
  RUNNING: { label: "Running", tone: "info" },
  SUCCEEDED: { label: "Succeeded", tone: "success" },
  SKIPPED: { label: "Skipped", tone: "neutral" },
  FAILED: { label: "Failed", tone: "danger" },
  UNREACHABLE: { label: "Unreachable", tone: "danger" },
  ABANDONED: { label: "Abandoned", tone: "warning" },
};
