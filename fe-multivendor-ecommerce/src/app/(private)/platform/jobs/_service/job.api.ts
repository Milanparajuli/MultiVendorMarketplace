import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export const jobAPI = {
  getRuns: { controllerName: "/platform/job-runs", actionName: "PLATFORM_JOB_RUNS", requestMethod: RequestMethod.GET },
  pauseEverywhere: { controllerName: "/platform/jobs/{jobKey}/pause", actionName: "PLATFORM_JOB_PAUSE", requestMethod: RequestMethod.PUT },
  resumeEverywhere: { controllerName: "/platform/jobs/{jobKey}/pause", actionName: "PLATFORM_JOB_RESUME", requestMethod: RequestMethod.DELETE },
} satisfies Record<string, ApiDetail>;
