import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ApiDetail, apiRequest } from "@/lib/api-request";
import type { ManualPayment, PaymentInstructions, PaymentRow, ProviderCredential, Refund, StaffPayment } from "../_schema/payment.schema";
import { orderAPI } from "../orders/_service/order.api";
import { paymentAPI } from "./payment.api";

type Filters = Record<string, string | boolean | undefined>;

function useCursorList<T>(apiDetails: ApiDetail, filters: Filters, enabled = true) {
  return useInfiniteQuery({
    queryKey: [apiDetails.actionName, filters],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam, signal }) =>
      apiRequest<CursorPage<T>>({ apiDetails, params: { ...filters, cursor: pageParam, size: 20 }, signal }).then((r) => r.data),
    getNextPageParam: (last) => (last.hasMore ? (last.nextCursor ?? undefined) : undefined),
    enabled,
  });
}

export const usePayments = (filters: Filters, enabled = true) => useCursorList<PaymentRow>(paymentAPI.getPayments, filters, enabled);
export const useManualPayments = (filters: Filters, enabled = true) => useCursorList<ManualPayment>(paymentAPI.getManual, filters, enabled);

export const usePayment = (paymentId: string) =>
  useQuery({
    queryKey: [paymentAPI.getPayment.actionName, paymentId],
    queryFn: () => apiRequest<StaffPayment>({ apiDetails: paymentAPI.getPayment, pathParams: { paymentId } }),
    select: (res) => res.data,
  });

export const useRefunds = (orderId: string, enabled: boolean) =>
  useQuery({
    queryKey: [paymentAPI.getRefunds.actionName, orderId],
    queryFn: () => apiRequest<Refund[]>({ apiDetails: paymentAPI.getRefunds, params: { orderId } }),
    select: (res) => res.data,
    enabled,
  });

/**
 * A payment-side change. Refreshes every payment list and detail, and the order pages, whose paid and refunded
 * amounts follow from it.
 */
export function usePaymentMutation<V>(apiDetails: ApiDetail, toRequest: (v: V) => { pathParams?: Record<string, string>; body?: unknown; headers?: Record<string, string> }) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (v: V) => apiRequest({ apiDetails, ...toRequest(v) }),
    onSuccess: () =>
      Promise.all(
        [paymentAPI.getPayments, paymentAPI.getPayment, paymentAPI.getManual, paymentAPI.getRefunds, paymentAPI.getProviders, paymentAPI.getInstructions]
          .map((a) => queryClient.invalidateQueries({ queryKey: [a.actionName] }))
          .concat(queryClient.invalidateQueries({ queryKey: [orderAPI.getOrder.actionName] }), queryClient.invalidateQueries({ queryKey: [orderAPI.getOrders.actionName] })),
      ),
  });
}

export const useProviders = () =>
  useQuery({
    queryKey: [paymentAPI.getProviders.actionName],
    queryFn: () => apiRequest<ProviderCredential[]>({ apiDetails: paymentAPI.getProviders }),
    select: (res) => res.data,
  });

export const useInstructions = () =>
  useQuery({
    queryKey: [paymentAPI.getInstructions.actionName],
    queryFn: () => apiRequest<PaymentInstructions[]>({ apiDetails: paymentAPI.getInstructions }),
    select: (res) => res.data,
  });
