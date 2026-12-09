import { type ApiDetail, RequestMethod } from "@/lib/api-request";

/** What the overview counts; each feature page has its own descriptors for the full lists. */
export const adminOverviewAPI = {
  countStores: { controllerName: "/admin/vendors", actionName: "ADMIN_OVERVIEW_STORES", requestMethod: RequestMethod.GET },
  countProducts: { controllerName: "/admin/catalog/products", actionName: "ADMIN_OVERVIEW_PRODUCTS", requestMethod: RequestMethod.GET },
  countTransfers: { controllerName: "/admin/payments/manual", actionName: "ADMIN_OVERVIEW_TRANSFERS", requestMethod: RequestMethod.GET },
  recentOrders: { controllerName: "/admin/orders", actionName: "ADMIN_OVERVIEW_ORDERS", requestMethod: RequestMethod.GET },
} satisfies Record<string, ApiDetail>;

export interface OverviewOrderRow {
  id: string;
  orderNumber: string;
  status: string;
  paymentStatus: string;
  paymentMethod: string;
  totalPayable: number;
  storeCount: number;
  placedAt: string;
}
