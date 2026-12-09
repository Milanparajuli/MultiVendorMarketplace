import { z } from "zod";

export type JobRunStatus = "RUNNING" | "SUCCEEDED" | "SKIPPED" | "FAILED" | "UNREACHABLE" | "ABANDONED";

export interface JobRun {
  id: string;
  tenantId: string;
  slug: string;
  jobKey: string;
  service: string;
  trigger: string;
  status: JobRunStatus;
  processed: number;
  more: boolean;
  note: string | null;
  startedAt: string;
  finishedAt: string | null;
  millis: number | null;
}

export const pauseSchema = z.object({
  reason: z.string().trim().min(5, "Give a reason of at least 5 characters").max(300).regex(/^[^<>]*$/, "Remove < and > characters"),
  until: z.string().optional().refine((v) => !v || new Date(v).getTime() > Date.now(), "Pick a time in the future"),
});
export type PauseInput = z.infer<typeof pauseSchema>;
