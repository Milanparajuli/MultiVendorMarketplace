import { useInfiniteQuery, useMutation, useQueryClient } from "@tanstack/react-query";
import { type ApiDetail, apiRequest } from "@/lib/api-request";
import type { Review } from "@/lib/reviews/reviews";

/** A back-office review list (a store's, or the marketplace's), newest first. */
export const useReviewList = (apiDetails: ApiDetail, pathParams: Record<string, string>, params: Record<string, unknown>) =>
  useInfiniteQuery({
    queryKey: [apiDetails.actionName, pathParams, params],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => apiRequest<CursorPage<Review>>({ apiDetails, pathParams, params: { ...params, cursor: pageParam, size: 20 } }).then((r) => r.data),
    getNextPageParam: (last) => (last.hasMore ? (last.nextCursor ?? undefined) : undefined),
  });

/** A change to one review; the list it came from is reloaded. */
export function useReviewAction<V>(listAction: string, apiDetails: ApiDetail, toRequest: (v: V) => { pathParams: Record<string, string>; body?: unknown }) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (v: V) => apiRequest<Review>({ apiDetails, ...toRequest(v) }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [listAction] }),
  });
}
