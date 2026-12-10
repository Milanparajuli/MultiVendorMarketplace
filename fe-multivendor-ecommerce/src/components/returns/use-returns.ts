import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ApiDetail, apiRequest } from "@/lib/api-request";
import { RETURNS_KEY, type ReturnRow, returnAPI } from "@/lib/returns/returns";

/** A store's or every store's returns (paged), newest first, optionally by status. */
export function useReturnPages(apiDetails: ApiDetail, pathParams: Record<string, string>, status?: string) {
  return useInfiniteQuery({
    queryKey: [RETURNS_KEY, apiDetails.actionName, pathParams, status ?? "all"],
    initialPageParam: 0,
    queryFn: ({ pageParam }) =>
      apiRequest<PaginatedResponse<ReturnRow>>({ apiDetails, pathParams, params: { page: pageParam, size: 20, status } }).then((r) => r.data),
    getNextPageParam: (last) => (last.last ? undefined : last.page + 1),
  });
}

/** The signed-in customer's returns; for one order when `orderId` is given. */
export const useMyReturns = (orderId?: string) =>
  useQuery({
    queryKey: [RETURNS_KEY, returnAPI.getMine.actionName, orderId ?? "all"],
    queryFn: () => apiRequest<ReturnRow[]>({ apiDetails: returnAPI.getMine, params: { orderId } }),
    select: (res) => res.data,
  });

/** Any return action; afterwards every returns list and order view is fetched again (totals change on receipt). */
export function useReturnAction<V>(apiDetails: ApiDetail, toRequest: (v: V) => { pathParams?: Record<string, string>; body?: unknown }) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (v: V) => apiRequest({ apiDetails, ...toRequest(v) }),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: [RETURNS_KEY] });
      void queryClient.invalidateQueries({ queryKey: ["MY_ORDER"] });
    },
  });
}
