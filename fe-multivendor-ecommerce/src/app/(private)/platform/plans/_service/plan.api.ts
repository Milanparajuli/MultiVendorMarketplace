import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export const planAPI = {
  createPlan: { controllerName: "/platform/plans", actionName: "PLATFORM_PLAN_CREATE", requestMethod: RequestMethod.POST },
  updatePlan: { controllerName: "/platform/plans/{planId}", actionName: "PLATFORM_PLAN_UPDATE", requestMethod: RequestMethod.PUT },
} satisfies Record<string, ApiDetail>;
