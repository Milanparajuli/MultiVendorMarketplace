import { type ApiDetail, RequestMethod } from "@/lib/api-request";

const base = "/sales/vendors/{vendorId}/orders";
const one = `${base}/{vendorOrderId}`;

export const saleAPI = {
  getSales: { controllerName: base, actionName: "SELLER_SALES", requestMethod: RequestMethod.GET },
  getSale: { controllerName: one, actionName: "SELLER_SALE", requestMethod: RequestMethod.GET },
  accept: { controllerName: `${one}/accept`, actionName: "SELLER_SALE_ACCEPT", requestMethod: RequestMethod.POST },
  reject: { controllerName: `${one}/reject`, actionName: "SELLER_SALE_REJECT", requestMethod: RequestMethod.POST },
  dispatch: { controllerName: `${one}/dispatch`, actionName: "SELLER_SALE_DISPATCH", requestMethod: RequestMethod.POST },
} satisfies Record<string, ApiDetail>;
