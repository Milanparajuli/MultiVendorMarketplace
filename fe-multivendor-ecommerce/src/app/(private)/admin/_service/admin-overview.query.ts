import { useQuery } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import { adminOverviewAPI, type OverviewOrderRow } from "./admin-overview.api";

const total = (apiDetails: (typeof adminOverviewAPI)[keyof typeof adminOverviewAPI], params: Record<string, string | number>, enabled: boolean) => ({
  queryKey: [apiDetails.actionName, params],
  queryFn: () => apiRequest<PaginatedResponse<unknown>>({ apiDetails, params: { ...params, page: 0, size: 1 } }),
  select: (res: BackendSuccessResponse<PaginatedResponse<unknown>>) => res.data.totalElements,
  enabled,
});

export const useStoresWaiting = (enabled: boolean) => useQuery(total(adminOverviewAPI.countStores, { status: "PENDING_REVIEW" }, enabled));
export const useProductsWaiting = (enabled: boolean) => useQuery(total(adminOverviewAPI.countProducts, { status: "PENDING_APPROVAL" }, enabled));

/** Orders placed since local midnight. */
export const useOrdersToday = (enabled: boolean) => {
  const midnight = new Date();
  midnight.setHours(0, 0, 0, 0);
  return useQuery(total(adminOverviewAPI.recentOrders, { from: midnight.toISOString() }, enabled));
};

/** Transfers waiting for a check: cursor-paged, so count one page of up to 100. */
export const useTransfersWaiting = (enabled: boolean) =>
  useQuery({
    queryKey: [adminOverviewAPI.countTransfers.actionName],
    queryFn: () => apiRequest<CursorPage<unknown>>({ apiDetails: adminOverviewAPI.countTransfers, params: { status: "SUBMITTED", size: 100 } }),
    select: (res) => ({ count: res.data.content.length, more: res.data.hasMore }),
    enabled,
  });

export const useRecentOrders = (enabled: boolean) =>
  useQuery({
    queryKey: [adminOverviewAPI.recentOrders.actionName, "recent"],
    queryFn: () => apiRequest<PaginatedResponse<OverviewOrderRow>>({ apiDetails: adminOverviewAPI.recentOrders, params: { page: 0, size: 6 } }),
    select: (res) => res.data.content,
    enabled,
  });
