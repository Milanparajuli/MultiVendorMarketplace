import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ApiDetail, apiRequest } from "@/lib/api-request";
import type { CreateTenantInput, Tenant, TenantListParams, TenantRow } from "../_schema/marketplace.schema";
import { marketplaceAPI } from "./marketplace.api";

export const tenantKey = (tenantId: string) => [marketplaceAPI.getTenant.actionName, tenantId] as const;

export const useTenants = (params: TenantListParams) =>
  useQuery({
    queryKey: [marketplaceAPI.getTenants.actionName, params],
    queryFn: ({ signal }) => apiRequest<PaginatedResponse<TenantRow>>({ apiDetails: marketplaceAPI.getTenants, params: { ...params }, signal }),
    select: (res) => res.data,
    placeholderData: keepPreviousData,
  });

/** While a new marketplace is being set up, poll until every service reports ready. */
export const useTenant = (tenantId: string) =>
  useQuery({
    queryKey: tenantKey(tenantId),
    queryFn: ({ signal }) => apiRequest<Tenant>({ apiDetails: marketplaceAPI.getTenant, pathParams: { tenantId }, signal }),
    select: (res) => res.data,
    refetchInterval: (query) => (query.state.data?.data.status === "PROVISIONING" ? 1500 : false),
  });

export const useCreateTenant = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: CreateTenantInput) => apiRequest<Tenant>({ apiDetails: marketplaceAPI.createTenant, body }),
    onSuccess: (res) => {
      queryClient.setQueryData(tenantKey(res.data.id), res);
      void queryClient.invalidateQueries({ queryKey: [marketplaceAPI.getTenants.actionName] });
    },
  });
};

/**
 * Every change on one marketplace answers with the whole marketplace: store it, and refresh the list (status,
 * plan and name appear there).
 */
export function useTenantMutation<V>(tenantId: string, apiDetails: ApiDetail, toRequest: (vars: V) => { pathParams?: Record<string, string>; body?: unknown }) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (vars: V) => {
      const { pathParams, body } = toRequest(vars);
      return apiRequest<Tenant>({ apiDetails, pathParams: { tenantId, ...pathParams }, body });
    },
    onSuccess: (res) => {
      queryClient.setQueryData(tenantKey(tenantId), res);
      void queryClient.invalidateQueries({ queryKey: [marketplaceAPI.getTenants.actionName] });
    },
  });
}
