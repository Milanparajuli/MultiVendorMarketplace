import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export const shopAPI = {
  getProducts: { controllerName: "/products", actionName: "SHOP_PRODUCTS", requestMethod: RequestMethod.GET },
  getProduct: { controllerName: "/products/{slug}", actionName: "SHOP_PRODUCT", requestMethod: RequestMethod.GET },
  getStores: { controllerName: "/stores", actionName: "SHOP_STORES", requestMethod: RequestMethod.GET },
  getStore: { controllerName: "/stores/{slug}", actionName: "SHOP_STORE", requestMethod: RequestMethod.GET },
} satisfies Record<string, ApiDetail>;
