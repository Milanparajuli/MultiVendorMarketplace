import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export const couponAPI = {
  getCoupons: { controllerName: "/admin/coupons", actionName: "ADMIN_COUPONS", requestMethod: RequestMethod.GET },
  createCoupon: { controllerName: "/admin/coupons", actionName: "ADMIN_COUPON_CREATE", requestMethod: RequestMethod.POST },
  updateCoupon: { controllerName: "/admin/coupons/{couponId}", actionName: "ADMIN_COUPON_UPDATE", requestMethod: RequestMethod.PUT },
} satisfies Record<string, ApiDetail>;
