import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import type { ProductDetail, ProductRow, ProductStatus } from "../_schema/product.schema";
import { productAPI } from "./product.api";

export const useProducts = (params: { status: ProductStatus; q?: string; page: number }) =>
  useQuery({
    queryKey: [productAPI.getProducts.actionName, params],
    queryFn: ({ signal }) => apiRequest<PaginatedResponse<ProductRow>>({ apiDetails: productAPI.getProducts, params: { ...params, size: 20 }, signal }),
    select: (res) => res.data,
    placeholderData: keepPreviousData,
  });

export const useProduct = (productId: string) =>
  useQuery({
    queryKey: [productAPI.getProduct.actionName, productId],
    queryFn: () => apiRequest<ProductDetail>({ apiDetails: productAPI.getProduct, pathParams: { productId } }),
    select: (res) => res.data,
  });

/** approve, reject or remove; refreshes the queue and the product. */
export const useModerate = (productId: string) => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ action, reason }: { action: "approve" | "reject" | "remove"; reason?: string }) =>
      apiRequest({ apiDetails: productAPI[action], pathParams: { productId }, body: reason === undefined ? undefined : { reason } }),
    onSuccess: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: [productAPI.getProducts.actionName] }),
        queryClient.invalidateQueries({ queryKey: [productAPI.getProduct.actionName, productId] }),
      ]),
  });
};
