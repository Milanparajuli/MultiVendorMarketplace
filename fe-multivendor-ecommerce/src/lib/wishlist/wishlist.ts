import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export const wishlistAPI = {
  getList: { controllerName: "/catalog/wishlist", actionName: "WISHLIST", requestMethod: RequestMethod.GET },
  getIds: { controllerName: "/catalog/wishlist/ids", actionName: "WISHLIST_IDS", requestMethod: RequestMethod.GET },
  add: { controllerName: "/catalog/wishlist/{productId}", actionName: "WISHLIST_ADD", requestMethod: RequestMethod.PUT },
  remove: { controllerName: "/catalog/wishlist/{productId}", actionName: "WISHLIST_REMOVE", requestMethod: RequestMethod.DELETE },
} satisfies Record<string, ApiDetail>;
