import { type ApiDetail, RequestMethod } from "@/lib/api-request";

const o = "/admin/orders";
const part = `${o}/vendor-orders/{vendorOrderId}`;

export const orderAPI = {
  getOrders: { controllerName: o, actionName: "ADMIN_ORDERS", requestMethod: RequestMethod.GET },
  getOrder: { controllerName: `${o}/{orderId}`, actionName: "ADMIN_ORDER", requestMethod: RequestMethod.GET },
  cancel: { controllerName: `${o}/{orderId}/cancel`, actionName: "ADMIN_ORDER_CANCEL", requestMethod: RequestMethod.POST },
  delivery: { controllerName: `${part}/delivery`, actionName: "ADMIN_ORDER_DELIVERY", requestMethod: RequestMethod.POST },
  reattempt: { controllerName: `${part}/reattempt`, actionName: "ADMIN_ORDER_REATTEMPT", requestMethod: RequestMethod.POST },
  returnToVendor: { controllerName: `${part}/return-to-vendor`, actionName: "ADMIN_ORDER_RETURN", requestMethod: RequestMethod.POST },
} satisfies Record<string, ApiDetail>;
