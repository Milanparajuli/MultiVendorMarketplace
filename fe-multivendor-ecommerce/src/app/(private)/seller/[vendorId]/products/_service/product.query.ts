import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ApiDetail, apiRequest } from "@/lib/api-request";
import type { Product, ProductRow } from "../_schema/product.schema";
import { sellerProductAPI } from "./product.api";

export const useSellerProducts = (vendorId: string, params: { status?: string; q?: string; page: number; size: number }) =>
  useQuery({
    queryKey: [sellerProductAPI.getProducts.actionName, vendorId, params],
    queryFn: ({ signal }) => apiRequest<PaginatedResponse<ProductRow>>({ apiDetails: sellerProductAPI.getProducts, pathParams: { vendorId }, params: { ...params, sort: "updatedAt,desc" }, signal }),
    select: (res) => res.data,
    placeholderData: keepPreviousData,
  });

const productKey = (vendorId: string, productId: string) => [sellerProductAPI.getProduct.actionName, vendorId, productId] as const;

export const useSellerProduct = (vendorId: string, productId: string) =>
  useQuery({
    queryKey: productKey(vendorId, productId),
    queryFn: () => apiRequest<Product>({ apiDetails: sellerProductAPI.getProduct, pathParams: { vendorId, productId } }),
    select: (res) => res.data,
  });

export const useCreateProduct = (vendorId: string) => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: unknown) => apiRequest<Product>({ apiDetails: sellerProductAPI.create, pathParams: { vendorId }, body }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [sellerProductAPI.getProducts.actionName, vendorId] }),
  });
};

/** Any change to one product: reload it, the list and the stock list (variants appear there). */
export function useProductAction<V>(vendorId: string, productId: string, apiDetails: ApiDetail, toRequest: (v: V) => { pathParams?: Record<string, string>; body?: unknown } = () => ({})) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (v: V) => {
      const { pathParams, body } = toRequest(v);
      return apiRequest({ apiDetails, pathParams: { vendorId, productId, ...pathParams }, body });
    },
    onSuccess: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: productKey(vendorId, productId) }),
        queryClient.invalidateQueries({ queryKey: [sellerProductAPI.getProducts.actionName, vendorId] }),
        queryClient.invalidateQueries({ queryKey: ["SELLER_STOCK", vendorId] }),
      ]),
  });
}
