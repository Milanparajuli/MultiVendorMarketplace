"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { initApiRequest } from "@/lib/api-request";
import type { IOrder, IOrderParams } from "../schema/orders.interface";
import { orderAPI } from "./orders.api";

export const useGetOrders = (params: IOrderParams = {}) => useQuery({
  queryKey: [orderAPI.getOrders.actionName, params],
  queryFn: ({ signal }) => initApiRequest<IOrder[]>({
    apiDetails: orderAPI.getOrders,
    requestData: { page: params.page ?? 1, size: params.size ?? 10, status: params.status ?? "" },
    signal,
  }),
  select: (response) => response.data,
});

export const useCancelOrder = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: { id: number; reason: string }) => initApiRequest<IOrder>({
      apiDetails: orderAPI.cancelOrder,
      pathVariables: { id: payload.id },
      requestData: { reason: payload.reason },
    }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [orderAPI.getOrders.actionName] }),
  });
};
