import { type ApiDetail, RequestMethod } from "@/lib/api-request";

const t = "/platform/tenants";
const one = `${t}/{tenantId}`;

export const marketplaceAPI = {
  getTenants: { controllerName: t, actionName: "PLATFORM_TENANTS", requestMethod: RequestMethod.GET },
  getTenant: { controllerName: one, actionName: "PLATFORM_TENANT", requestMethod: RequestMethod.GET },
  createTenant: { controllerName: t, actionName: "PLATFORM_TENANT_CREATE", requestMethod: RequestMethod.POST },
  updateProfile: { controllerName: `${one}/profile`, actionName: "PLATFORM_TENANT_PROFILE", requestMethod: RequestMethod.PUT },
  changePlan: { controllerName: `${one}/plan`, actionName: "PLATFORM_TENANT_PLAN", requestMethod: RequestMethod.POST },
  suspend: { controllerName: `${one}/suspend`, actionName: "PLATFORM_TENANT_SUSPEND", requestMethod: RequestMethod.POST },
  markOverdue: { controllerName: `${one}/overdue`, actionName: "PLATFORM_TENANT_OVERDUE", requestMethod: RequestMethod.POST },
  reinstate: { controllerName: `${one}/reinstate`, actionName: "PLATFORM_TENANT_REINSTATE", requestMethod: RequestMethod.POST },
  terminate: { controllerName: `${one}/terminate`, actionName: "PLATFORM_TENANT_TERMINATE", requestMethod: RequestMethod.POST },
  setFeature: { controllerName: `${one}/features/{name}`, actionName: "PLATFORM_TENANT_FEATURE_SET", requestMethod: RequestMethod.PUT },
  clearFeature: { controllerName: `${one}/features/{name}`, actionName: "PLATFORM_TENANT_FEATURE_CLEAR", requestMethod: RequestMethod.DELETE },
  setLimit: { controllerName: `${one}/limits/{name}`, actionName: "PLATFORM_TENANT_LIMIT_SET", requestMethod: RequestMethod.PUT },
  clearLimit: { controllerName: `${one}/limits/{name}`, actionName: "PLATFORM_TENANT_LIMIT_CLEAR", requestMethod: RequestMethod.DELETE },
  setSetting: { controllerName: `${one}/settings/{name}`, actionName: "PLATFORM_TENANT_SETTING_SET", requestMethod: RequestMethod.PUT },
  clearSetting: { controllerName: `${one}/settings/{name}`, actionName: "PLATFORM_TENANT_SETTING_CLEAR", requestMethod: RequestMethod.DELETE },
  addDomain: { controllerName: `${one}/domains`, actionName: "PLATFORM_TENANT_DOMAIN_ADD", requestMethod: RequestMethod.POST },
  verifyDomain: { controllerName: `${one}/domains/{host}/verify`, actionName: "PLATFORM_TENANT_DOMAIN_VERIFY", requestMethod: RequestMethod.POST },
  removeDomain: { controllerName: `${one}/domains/{host}`, actionName: "PLATFORM_TENANT_DOMAIN_REMOVE", requestMethod: RequestMethod.DELETE },
  getJobs: { controllerName: `${one}/jobs`, actionName: "PLATFORM_TENANT_JOBS", requestMethod: RequestMethod.GET },
  setSchedule: { controllerName: `${one}/jobs/{jobKey}/schedule`, actionName: "PLATFORM_TENANT_JOB_SCHEDULE", requestMethod: RequestMethod.PUT },
  clearSchedule: { controllerName: `${one}/jobs/{jobKey}/schedule`, actionName: "PLATFORM_TENANT_JOB_SCHEDULE_CLEAR", requestMethod: RequestMethod.DELETE },
  pauseJob: { controllerName: `${one}/jobs/{jobKey}/pause`, actionName: "PLATFORM_TENANT_JOB_PAUSE", requestMethod: RequestMethod.PUT },
  resumeJob: { controllerName: `${one}/jobs/{jobKey}/pause`, actionName: "PLATFORM_TENANT_JOB_RESUME", requestMethod: RequestMethod.DELETE },
  runJob: { controllerName: `${one}/jobs/{jobKey}/runs`, actionName: "PLATFORM_TENANT_JOB_RUN", requestMethod: RequestMethod.POST },
} satisfies Record<string, ApiDetail>;
