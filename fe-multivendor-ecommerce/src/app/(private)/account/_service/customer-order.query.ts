import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ApiDetail, apiRequest } from "@/lib/api-request";
import type { OrderView } from "@/lib/orders/order.types";
import { type CustomerOrderRow, customerOrderAPI } from "./customer-order.api";

export const useMyOrders = (size = 20) =>
  useInfiniteQuery({
    queryKey: [customerOrderAPI.getOrders.actionName, size],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => apiRequest<CursorPage<CustomerOrderRow>>({ apiDetails: customerOrderAPI.getOrders, params: { cursor: pageParam, size } }).then((r) => r.data),
    getNextPageParam: (last) => (last.hasMore ? (last.nextCursor ?? undefined) : undefined),
  });

export const myOrderKey = (orderId: string) => [customerOrderAPI.getOrder.actionName, orderId] as const;

/** While a payment is being confirmed the page asks again every few seconds. */
export const useMyOrder = (orderId: string, poll = false) =>
  useQuery({
    queryKey: myOrderKey(orderId),
    queryFn: () => apiRequest<OrderView>({ apiDetails: customerOrderAPI.getOrder, pathParams: { orderId } }),
    select: (res) => res.data,
    refetchInterval: poll ? 4000 : false,
  });

export function useMyOrderAction<V>(orderId: string, apiDetails: ApiDetail, toRequest: (v: V) => { pathParams?: Record<string, string>; body?: unknown }) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (v: V) => {
      const { pathParams, body } = toRequest(v);
      return apiRequest<OrderView>({ apiDetails, pathParams: { orderId, ...pathParams }, body });
    },
    onSuccess: (res) => {
      queryClient.setQueryData(myOrderKey(orderId), res);
      void queryClient.invalidateQueries({ queryKey: [customerOrderAPI.getOrders.actionName] });
    },
  });
}
