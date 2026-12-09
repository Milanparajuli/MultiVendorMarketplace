import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export const activityAPI = {
  getLoginEvents: { controllerName: "/admin/devices/login-events", actionName: "ADMIN_LOGIN_EVENTS", requestMethod: RequestMethod.GET },
} satisfies Record<string, ApiDetail>;

export type LoginEventType = "SIGNED_IN" | "SIGN_IN_FAILED" | "SIGNED_OUT";

export interface LoginEvent {
  id: string;
  userId: string | null;
  eventType: LoginEventType;
  method: string | null;
  reason: string | null;
  deviceId: string | null;
  deviceName: string | null;
  platform: string | null;
  appVersion: string | null;
  ipAddress: string | null;
  userAgent: string | null;
  occurredAt: string;
}
