import { type ApiDetail, RequestMethod } from "@/lib/api-request";

const v = "/vendors/{vendorId}";

export const sellerAPI = {
  getMine: { controllerName: "/vendors/mine", actionName: "SELLER_MINE", requestMethod: RequestMethod.GET },
  getVendor: { controllerName: v, actionName: "SELLER_VENDOR", requestMethod: RequestMethod.GET },
  apply: { controllerName: "/vendors", actionName: "SELLER_APPLY", requestMethod: RequestMethod.POST },
  updateApplication: { controllerName: `${v}/application`, actionName: "SELLER_APPLICATION_UPDATE", requestMethod: RequestMethod.PUT },
  resubmit: { controllerName: `${v}/application/resubmit`, actionName: "SELLER_APPLICATION_RESUBMIT", requestMethod: RequestMethod.POST },
  updateProfile: { controllerName: `${v}/store-profile`, actionName: "SELLER_PROFILE_UPDATE", requestMethod: RequestMethod.PATCH },
} satisfies Record<string, ApiDetail>;
