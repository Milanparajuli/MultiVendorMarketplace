import { keepPreviousData, useInfiniteQuery, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ApiDetail, apiRequest } from "@/lib/api-request";
import type { Holding, Movement, StockItem } from "../_schema/inventory.schema";
import { warehouseAPI } from "../../../_service/warehouse.api";
import { inventoryAPI } from "./inventory.api";

export const useStock = (vendorId: string, params: { q?: string; lowStock?: boolean; page: number; size: number }) =>
  useQuery({
    queryKey: [inventoryAPI.getItems.actionName, vendorId, params],
    queryFn: ({ signal }) => apiRequest<PaginatedResponse<StockItem>>({ apiDetails: inventoryAPI.getItems, pathParams: { vendorId }, params: { ...params, sort: "sku,asc" }, signal }),
    select: (res) => res.data,
    placeholderData: keepPreviousData,
  });

export const useMovements = (vendorId: string, variantId: string) =>
  useInfiniteQuery({
    queryKey: [inventoryAPI.getMovements.actionName, vendorId, variantId],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) =>
      apiRequest<CursorPage<Movement>>({ apiDetails: inventoryAPI.getMovements, pathParams: { vendorId, variantId }, params: { cursor: pageParam, size: 30 } }).then((r) => r.data),
    getNextPageParam: (last) => (last.hasMore ? (last.nextCursor ?? undefined) : undefined),
  });

export const useHoldings = (vendorId: string, variantId: string) =>
  useQuery({
    queryKey: [inventoryAPI.getHoldings.actionName, vendorId, variantId],
    queryFn: () => apiRequest<Holding[]>({ apiDetails: inventoryAPI.getHoldings, pathParams: { vendorId, variantId } }),
    select: (res) => res.data,
  });

/** A stock change: refresh the list, that variant's history and the overview's low-stock count. */
export function useStockAction<V>(vendorId: string, variantId: string, apiDetails: ApiDetail, toBody: (v: V) => unknown) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (v: V) => apiRequest({ apiDetails, pathParams: { vendorId, variantId }, body: toBody(v) }),
    onSuccess: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: [inventoryAPI.getItems.actionName, vendorId] }),
        queryClient.invalidateQueries({ queryKey: [inventoryAPI.getMovements.actionName, vendorId, variantId] }),
        queryClient.invalidateQueries({ queryKey: ["SELLER_COUNT", "LOW_STOCK", vendorId] }),
        queryClient.invalidateQueries({ queryKey: [inventoryAPI.getHoldings.actionName, vendorId, variantId] }),
        queryClient.invalidateQueries({ queryKey: [warehouseAPI.getWarehouses.actionName, vendorId] }),
      ]),
  });
}
