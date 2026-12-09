import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export interface CustomerOrderRow {
  id: string;
  orderNumber: string;
  status: string;
  paymentStatus: string;
  paymentMethod: string;
  totalPayable: number;
  itemCount: number;
  storeCount: number;
  imageUrl: string | null;
  placedAt: string;
}

export const customerOrderAPI = {
  getOrders: { controllerName: "/orders", actionName: "MY_ORDERS", requestMethod: RequestMethod.GET },
  getOrder: { controllerName: "/orders/{orderId}", actionName: "MY_ORDER", requestMethod: RequestMethod.GET },
  cancel: { controllerName: "/orders/{orderId}/cancel", actionName: "MY_ORDER_CANCEL", requestMethod: RequestMethod.POST },
  cancelPart: { controllerName: "/orders/{orderId}/vendor-orders/{vendorOrderId}/cancel", actionName: "MY_ORDER_CANCEL_PART", requestMethod: RequestMethod.POST },
} satisfies Record<string, ApiDetail>;
