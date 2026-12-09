import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export const staffAPI = {
  getAccounts: { controllerName: "/admin/users", actionName: "ADMIN_USERS", requestMethod: RequestMethod.GET },
  createAccount: { controllerName: "/admin/users", actionName: "ADMIN_USER_CREATE", requestMethod: RequestMethod.POST },
  setRoles: { controllerName: "/admin/users/{id}/roles", actionName: "ADMIN_USER_ROLES", requestMethod: RequestMethod.PUT },
  setStatus: { controllerName: "/admin/users/{id}/status", actionName: "ADMIN_USER_STATUS", requestMethod: RequestMethod.PATCH },
  getDevices: { controllerName: "/admin/devices/users/{userId}", actionName: "ADMIN_USER_DEVICES", requestMethod: RequestMethod.GET },
} satisfies Record<string, ApiDetail>;
