import { type ApiDetail, RequestMethod } from "@/lib/api-request";

/** Used by more than one platform page: what a plan can contain, and the plans themselves. */
export const platformAPI = {
  getCatalogue: { controllerName: "/platform/catalogue", actionName: "PLATFORM_CATALOGUE", requestMethod: RequestMethod.GET },
  getJobs: { controllerName: "/platform/jobs", actionName: "PLATFORM_JOBS", requestMethod: RequestMethod.GET },
  getTenantCount: { controllerName: "/platform/tenants", actionName: "PLATFORM_TENANT_COUNT", requestMethod: RequestMethod.GET },
  getPlans: { controllerName: "/platform/plans", actionName: "PLATFORM_PLANS", requestMethod: RequestMethod.GET },
} satisfies Record<string, ApiDetail>;
