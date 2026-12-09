import { useQuery } from "@tanstack/react-query";
import { apiRequest, RequestMethod } from "@/lib/api-request";
import { CURRENT_TENANT_QUERY_KEY, type CurrentTenant } from "./current-tenant";

const api = { controllerName: "/tenant", actionName: CURRENT_TENANT_QUERY_KEY[0], requestMethod: RequestMethod.GET };

/** The marketplace's plan features and limits, for showing only what it can use. */
export const useCurrentTenant = () =>
  useQuery({
    queryKey: CURRENT_TENANT_QUERY_KEY,
    queryFn: () => apiRequest<CurrentTenant>({ apiDetails: api }),
    select: (res) => res.data,
    staleTime: 60_000,
  });

export const useHasFeature = (feature: string) => useCurrentTenant().data?.features.includes(feature) ?? false;
