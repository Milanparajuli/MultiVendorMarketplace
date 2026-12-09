import { type ApiDetail, RequestMethod } from "@/lib/api-request";

const items = "/inventory/vendors/{vendorId}/items";

export const inventoryAPI = {
  getItems: { controllerName: items, actionName: "SELLER_STOCK", requestMethod: RequestMethod.GET },
  getMovements: { controllerName: `${items}/{variantId}/movements`, actionName: "SELLER_STOCK_MOVEMENTS", requestMethod: RequestMethod.GET },
  addMovement: { controllerName: `${items}/{variantId}/movements`, actionName: "SELLER_STOCK_MOVE", requestMethod: RequestMethod.POST },
  setThreshold: { controllerName: `${items}/{variantId}/threshold`, actionName: "SELLER_STOCK_THRESHOLD", requestMethod: RequestMethod.PUT },
} satisfies Record<string, ApiDetail>;
