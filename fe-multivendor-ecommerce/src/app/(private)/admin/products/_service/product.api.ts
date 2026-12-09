import { type ApiDetail, RequestMethod } from "@/lib/api-request";

const p = "/admin/catalog/products";

export const productAPI = {
  getProducts: { controllerName: p, actionName: "ADMIN_PRODUCTS", requestMethod: RequestMethod.GET },
  getProduct: { controllerName: `${p}/{productId}`, actionName: "ADMIN_PRODUCT", requestMethod: RequestMethod.GET },
  approve: { controllerName: `${p}/{productId}/approve`, actionName: "ADMIN_PRODUCT_APPROVE", requestMethod: RequestMethod.POST },
  reject: { controllerName: `${p}/{productId}/reject`, actionName: "ADMIN_PRODUCT_REJECT", requestMethod: RequestMethod.POST },
  remove: { controllerName: `${p}/{productId}/remove`, actionName: "ADMIN_PRODUCT_REMOVE", requestMethod: RequestMethod.POST },
} satisfies Record<string, ApiDetail>;
