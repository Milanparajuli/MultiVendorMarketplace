import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ApiDetail, apiRequest } from "@/lib/api-request";
import type { Sale, SaleRow } from "../_schema/sale.schema";
import { saleAPI } from "./sale.api";

export const useSales = (vendorId: string, params: { status?: string; page: number; size: number }) =>
  useQuery({
    queryKey: [saleAPI.getSales.actionName, vendorId, params],
    queryFn: ({ signal }) => apiRequest<PaginatedResponse<SaleRow>>({ apiDetails: saleAPI.getSales, pathParams: { vendorId }, params, signal }),
    select: (res) => res.data,
    placeholderData: keepPreviousData,
  });

const saleKey = (vendorId: string, vendorOrderId: string) => [saleAPI.getSale.actionName, vendorId, vendorOrderId] as const;

export const useSale = (vendorId: string, vendorOrderId: string) =>
  useQuery({
    queryKey: saleKey(vendorId, vendorOrderId),
    queryFn: () => apiRequest<Sale>({ apiDetails: saleAPI.getSale, pathParams: { vendorId, vendorOrderId } }),
    select: (res) => res.data,
  });

/** Accept, decline or dispatch: answers with the order; the list and the overview counts change too. */
export function useSaleAction<V>(vendorId: string, vendorOrderId: string, apiDetails: ApiDetail, toBody: (v: V) => unknown = () => undefined) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (v: V) => apiRequest<Sale>({ apiDetails, pathParams: { vendorId, vendorOrderId }, body: toBody(v) }),
    onSuccess: (res) => {
      queryClient.setQueryData(saleKey(vendorId, vendorOrderId), res);
      void queryClient.invalidateQueries({ queryKey: [saleAPI.getSales.actionName, vendorId] });
      void queryClient.invalidateQueries({ queryKey: ["SELLER_COUNT"] });
    },
  });
}
