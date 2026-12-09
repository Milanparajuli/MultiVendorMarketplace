import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ApiDetail, apiRequest } from "@/lib/api-request";
import { marketplaceAPI } from "./marketplace.api";

/** One scheduled job as it runs for one marketplace. */
export interface MarketplaceJob {
  key: string;
  service: string;
  description: string;
  schedule: string;
  customSchedule: boolean;
  scheduleReason: string | null;
  paused: boolean;
  pauseReason: string | null;
  pausedUntil: string | null;
  pausedEverywhere: boolean;
  nextRunAt: string | null;
  running: boolean;
  lastOutcome: string | null;
  lastNote: string | null;
  lastFinishedAt: string | null;
  lastSucceededAt: string | null;
  consecutiveFailures: number;
  failing: boolean;
}

const jobsKey = (tenantId: string) => [marketplaceAPI.getJobs.actionName, tenantId];

export const useMarketplaceJobs = (tenantId: string) =>
  useQuery({
    queryKey: jobsKey(tenantId),
    queryFn: ({ signal }) => apiRequest<MarketplaceJob[]>({ apiDetails: marketplaceAPI.getJobs, pathParams: { tenantId }, signal }),
    select: (res) => res.data,
    refetchInterval: (q) => (q.state.data?.data.some((j) => j.running) ? 3000 : false),
  });

/** A change to one job of one marketplace; the list shows the job as the answer returns it. */
export function useMarketplaceJobAction(tenantId: string, apiDetails: ApiDetail) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ jobKey, body }: { jobKey: string; body?: unknown }) =>
      apiRequest<MarketplaceJob>({ apiDetails, pathParams: { tenantId, jobKey }, body }),
    onSuccess: (res) =>
      queryClient.setQueryData<{ data: MarketplaceJob[] }>(jobsKey(tenantId), (old) =>
        old ? { ...old, data: old.data.map((j) => (j.key === res.data.key ? res.data : j)) } : old,
      ),
  });
}
