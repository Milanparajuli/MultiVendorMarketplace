import { type ApiDetail, RequestMethod } from "@/lib/api-request";

/** Lookups used by several back-office pages. */
export const adminSharedAPI = {
  getCategories: { controllerName: "/admin/catalog/categories", actionName: "ADMIN_CATEGORIES", requestMethod: RequestMethod.GET },
  getStores: { controllerName: "/admin/vendors", actionName: "ADMIN_STORES", requestMethod: RequestMethod.GET },
  getStore: { controllerName: "/admin/vendors/{vendorId}", actionName: "ADMIN_STORE", requestMethod: RequestMethod.GET },
  getCommissionRange: { controllerName: "/admin/catalog/commission-rules/range", actionName: "ADMIN_COMMISSION_RANGE", requestMethod: RequestMethod.GET },
} satisfies Record<string, ApiDetail>;
