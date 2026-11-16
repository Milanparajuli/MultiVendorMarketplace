import type { ApiDetailType } from "@/lib/api-request";
import { RequestMethod } from "@/lib/api-request";

const orderBaseUrl = "/customer/orders";

export const orderAPI: Record<string, ApiDetailType> = {
  getOrders: { controllerName: `${orderBaseUrl}/list`, actionName: "GET_ORDERS", requestMethod: RequestMethod.POST },
  getOrderById: { controllerName: `${orderBaseUrl}/{id}`, actionName: "GET_ORDER_BY_ID", requestMethod: RequestMethod.GET },
  cancelOrder: { controllerName: `${orderBaseUrl}/{id}/cancel`, actionName: "CANCEL_ORDER", requestMethod: RequestMethod.POST },
};
