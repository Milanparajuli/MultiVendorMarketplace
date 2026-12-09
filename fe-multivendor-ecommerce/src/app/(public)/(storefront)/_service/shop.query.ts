import { useInfiniteQuery, useQuery } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import type { ProductCard, ProductFilters, PublicProduct, PublicStorePage, StoreCard } from "../_schema/shop.schema";
import { shopAPI } from "./shop.api";

export const useShopProducts = (filters: ProductFilters, size = 24) =>
  useInfiniteQuery({
    queryKey: [shopAPI.getProducts.actionName, filters, size],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam, signal }) =>
      apiRequest<CursorPage<ProductCard>>({ apiDetails: shopAPI.getProducts, params: { ...filters, cursor: pageParam, size }, signal }).then((r) => r.data),
    getNextPageParam: (last) => (last.hasMore ? (last.nextCursor ?? undefined) : undefined),
    staleTime: 30_000,
  });

export const useShopProduct = (slug: string) =>
  useQuery({
    queryKey: [shopAPI.getProduct.actionName, slug],
    queryFn: () => apiRequest<PublicProduct>({ apiDetails: shopAPI.getProduct, pathParams: { slug } }),
    select: (res) => res.data,
    meta: { disableFailureToast: true },
  });

export const useShopStores = (q: string | undefined) =>
  useInfiniteQuery({
    queryKey: [shopAPI.getStores.actionName, q],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam, signal }) =>
      apiRequest<CursorPage<StoreCard>>({ apiDetails: shopAPI.getStores, params: { q, cursor: pageParam, size: 24 }, signal }).then((r) => r.data),
    getNextPageParam: (last) => (last.hasMore ? (last.nextCursor ?? undefined) : undefined),
  });

export const useShopStore = (slug: string) =>
  useQuery({
    queryKey: [shopAPI.getStore.actionName, slug],
    queryFn: () => apiRequest<PublicStorePage>({ apiDetails: shopAPI.getStore, pathParams: { slug } }),
    select: (res) => res.data,
    meta: { disableFailureToast: true },
  });
