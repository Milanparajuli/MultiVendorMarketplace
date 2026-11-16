import type { ApiDetailType } from "@/lib/api-request";
import { RequestBodyType, RequestMethod } from "@/lib/api-request";

export const catalogAPI: Record<string, ApiDetailType> = {
  getProducts: {
    controllerName: "/catalog/products",
    actionName: "GET_PRODUCTS",
    requestMethod: RequestMethod.GET,
    requestBodyType: RequestBodyType.NO_AUTH,
    revalidate: 60,
    tags: ["products"],
  },
  getProductBySlug: {
    controllerName: "/catalog/products/{slug}",
    actionName: "GET_PRODUCT_BY_SLUG",
    requestMethod: RequestMethod.GET,
    requestBodyType: RequestBodyType.NO_AUTH,
    revalidate: 60,
    tags: ["products"],
  },
};
