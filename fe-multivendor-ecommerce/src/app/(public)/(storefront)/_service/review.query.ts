import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import { type MyReview, type ProductReviews, type Review, reviewAPI } from "@/lib/reviews/reviews";
import { useAuth } from "@/providers/auth-context";
import { shopAPI } from "./shop.api";

export const useProductReviews = (productId: string, rating?: number) =>
  useInfiniteQuery({
    queryKey: [reviewAPI.getForProduct.actionName, productId, rating ?? null],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) =>
      apiRequest<ProductReviews>({ apiDetails: reviewAPI.getForProduct, pathParams: { productId }, params: { rating, cursor: pageParam, size: 10 } }).then((r) => r.data),
    getNextPageParam: (last) => (last.reviews.hasMore ? (last.reviews.nextCursor ?? undefined) : undefined),
  });

/** Whether the signed-in shopper may review this product, and their review. */
export function useMyReview(productId: string) {
  const { status } = useAuth();
  return useQuery({
    queryKey: [reviewAPI.getMine.actionName, productId],
    queryFn: () => apiRequest<MyReview>({ apiDetails: reviewAPI.getMine, pathParams: { productId } }),
    select: (res) => res.data,
    enabled: status === "authenticated",
  });
}

/** Writing or deleting a review changes the list, the summary and the product's rating. */
export function useReviewMutation<V>(productId: string, run: (v: V) => Promise<unknown>) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: run,
    onSuccess: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: [reviewAPI.getForProduct.actionName, productId] }),
        queryClient.invalidateQueries({ queryKey: [reviewAPI.getMine.actionName, productId] }),
        queryClient.invalidateQueries({ queryKey: [shopAPI.getProduct.actionName] }),
      ]),
  });
}

export const writeReview = (productId: string) => (body: { rating: number; title: string | null; body: string | null }) =>
  apiRequest<Review>({ apiDetails: reviewAPI.write, pathParams: { productId }, body });
export const deleteReview = (productId: string) => () => apiRequest({ apiDetails: reviewAPI.deleteMine, pathParams: { productId } });
