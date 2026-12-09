import { useQuery } from "@tanstack/react-query";
import { RequestMethod, apiRequest } from "@/lib/api-request";

/** How many rows a filtered list has, read from a one-row page. */
function useCount(key: string, controllerName: string, vendorId: string, params: Record<string, string | boolean>, enabled: boolean) {
  return useQuery({
    queryKey: ["SELLER_COUNT", key, vendorId],
    queryFn: () =>
      apiRequest<PaginatedResponse<unknown>>({ apiDetails: { controllerName, actionName: `SELLER_COUNT_${key}`, requestMethod: RequestMethod.GET }, pathParams: { vendorId }, params: { ...params, size: 1 } }),
    select: (res) => res.data.totalElements,
    enabled,
  });
}

export function useSellerCounts(vendorId: string, can: { orders: boolean; products: boolean; stock: boolean }) {
  return {
    toAccept: useCount("TO_ACCEPT", "/sales/vendors/{vendorId}/orders", vendorId, { status: "AWAITING_ACCEPTANCE" }, can.orders),
    toShip: useCount("TO_SHIP", "/sales/vendors/{vendorId}/orders", vendorId, { status: "ACCEPTED" }, can.orders),
    lowStock: useCount("LOW_STOCK", "/inventory/vendors/{vendorId}/items", vendorId, { lowStock: true }, can.stock),
    inReview: useCount("IN_REVIEW", "/catalog/vendors/{vendorId}/products", vendorId, { status: "PENDING_APPROVAL" }, can.products),
    live: useCount("LIVE", "/catalog/vendors/{vendorId}/products", vendorId, { status: "ACTIVE" }, can.products),
  };
}
