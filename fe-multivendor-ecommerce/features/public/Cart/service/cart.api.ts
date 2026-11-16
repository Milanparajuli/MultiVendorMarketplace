import type { ApiDetailType } from "@/lib/api-request";
import { RequestBodyType, RequestMethod } from "@/lib/api-request";

export const cartAPI: Record<string, ApiDetailType> = {
  getCart: { controllerName: "/cart", actionName: "GET_CART", requestMethod: RequestMethod.GET },
  addToCart: { controllerName: "/cart/items", actionName: "ADD_TO_CART", requestMethod: RequestMethod.POST, requestBodyType: RequestBodyType.JSON },
};
