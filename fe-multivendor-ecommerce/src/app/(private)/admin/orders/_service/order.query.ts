import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ApiDetail, apiRequest } from "@/lib/api-request";
import type { OrderView } from "@/lib/orders/order.types";
import type { AdminOrderListParams, AdminOrderRow } from "../_schema/order.schema";
import { orderAPI } from "./order.api";

export const useAdminOrders = (params: AdminOrderListParams) =>
  useQuery({
    queryKey: [orderAPI.getOrders.actionName, params],
    queryFn: ({ signal }) => apiRequest<PaginatedResponse<AdminOrderRow>>({ apiDetails: orderAPI.getOrders, params: { ...params }, signal }),
    select: (res) => res.data,
    placeholderData: keepPreviousData,
  });

const orderKey = (orderId: string) => [orderAPI.getOrder.actionName, orderId] as const;

export const useAdminOrder = (orderId: string) =>
  useQuery({
    queryKey: orderKey(orderId),
    queryFn: () => apiRequest<OrderView>({ apiDetails: orderAPI.getOrder, pathParams: { orderId } }),
    select: (res) => res.data,
  });

/** Every action answers with the whole order: store it and refresh the list. */
export function useOrderAction<V>(orderId: string, apiDetails: ApiDetail, toRequest: (v: V) => { pathParams?: Record<string, string>; body?: unknown }) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (v: V) => {
      const { pathParams, body } = toRequest(v);
      return apiRequest<OrderView>({ apiDetails, pathParams: { orderId, ...pathParams }, body });
    },
    onSuccess: (res) => {
      queryClient.setQueryData(orderKey(orderId), res);
      void queryClient.invalidateQueries({ queryKey: [orderAPI.getOrders.actionName] });
    },
  });
}
