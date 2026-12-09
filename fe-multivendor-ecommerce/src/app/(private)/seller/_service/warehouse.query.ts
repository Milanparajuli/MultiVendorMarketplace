import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ApiDetail, apiRequest } from "@/lib/api-request";
import { type Warehouse, warehouseAPI } from "./warehouse.api";

export const useWarehouses = (vendorId: string) =>
  useQuery({
    queryKey: [warehouseAPI.getWarehouses.actionName, vendorId],
    queryFn: () => apiRequest<Warehouse[]>({ apiDetails: warehouseAPI.getWarehouses, pathParams: { vendorId } }),
    select: (res) => res.data,
  });

export function useWarehouseAction<V>(vendorId: string, apiDetails: ApiDetail, toRequest: (v: V) => { pathParams?: Record<string, string>; body?: unknown }) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (v: V) => {
      const r = toRequest(v);
      return apiRequest<Warehouse>({ apiDetails, pathParams: { vendorId, ...r.pathParams }, body: r.body });
    },
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [warehouseAPI.getWarehouses.actionName, vendorId] }),
  });
}
