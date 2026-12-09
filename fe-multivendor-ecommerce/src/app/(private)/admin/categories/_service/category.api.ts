import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export const categoryAPI = {
  createCategory: { controllerName: "/admin/catalog/categories", actionName: "ADMIN_CATEGORY_CREATE", requestMethod: RequestMethod.POST },
  updateCategory: { controllerName: "/admin/catalog/categories/{categoryId}", actionName: "ADMIN_CATEGORY_UPDATE", requestMethod: RequestMethod.PUT },
} satisfies Record<string, ApiDetail>;
