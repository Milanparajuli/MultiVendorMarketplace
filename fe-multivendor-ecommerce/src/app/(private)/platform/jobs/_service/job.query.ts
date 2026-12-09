import { useInfiniteQuery, useMutation, useQueryClient } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import { platformAPI } from "../../_service/platform.api";
import type { JobRun, JobRunStatus, PauseInput } from "../_schema/job.schema";
import { jobAPI } from "./job.api";

export const useJobRuns = (filters: { jobKey?: string; status?: JobRunStatus }) =>
  useInfiniteQuery({
    queryKey: [jobAPI.getRuns.actionName, filters],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam, signal }) =>
      apiRequest<CursorPage<JobRun>>({ apiDetails: jobAPI.getRuns, params: { ...filters, cursor: pageParam, size: 50 }, signal }).then((r) => r.data),
    getNextPageParam: (last) => (last.hasMore ? (last.nextCursor ?? undefined) : undefined),
  });

export const usePauseJob = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ jobKey, reason, until }: PauseInput & { jobKey: string }) =>
      apiRequest<null>({ apiDetails: jobAPI.pauseEverywhere, pathParams: { jobKey }, body: { reason, until: until ? new Date(until).toISOString() : null } }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [platformAPI.getJobs.actionName] }),
  });
};

export const useResumeJob = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (jobKey: string) => apiRequest<null>({ apiDetails: jobAPI.resumeEverywhere, pathParams: { jobKey } }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [platformAPI.getJobs.actionName] }),
  });
};
