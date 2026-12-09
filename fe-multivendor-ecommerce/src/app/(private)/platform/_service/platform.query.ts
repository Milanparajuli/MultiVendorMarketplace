import { useQuery } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import type { Catalogue, PlatformJob, Plan, TenantStatus } from "../_schema/platform.schema";
import { platformAPI } from "./platform.api";

export const useCatalogue = () =>
  useQuery({
    queryKey: [platformAPI.getCatalogue.actionName],
    queryFn: () => apiRequest<Catalogue>({ apiDetails: platformAPI.getCatalogue }),
    select: (res) => res.data,
    // Changes only with a backend release.
    staleTime: Infinity,
  });

export const usePlans = () =>
  useQuery({
    queryKey: [platformAPI.getPlans.actionName],
    queryFn: () => apiRequest<Plan[]>({ apiDetails: platformAPI.getPlans }),
    select: (res) => res.data,
  });

export const usePlatformJobs = () =>
  useQuery({
    queryKey: [platformAPI.getJobs.actionName],
    queryFn: () => apiRequest<PlatformJob[]>({ apiDetails: platformAPI.getJobs }),
    select: (res) => res.data,
  });

/** How many marketplaces are in a state (one row is fetched; only the total is used). */
export const useTenantCount = (status?: TenantStatus) =>
  useQuery({
    queryKey: [platformAPI.getTenantCount.actionName, status ?? "ALL"],
    queryFn: () => apiRequest<PaginatedResponse<unknown>>({ apiDetails: platformAPI.getTenantCount, params: { status, page: 0, size: 1 } }),
    select: (res) => res.data.totalElements,
  });
