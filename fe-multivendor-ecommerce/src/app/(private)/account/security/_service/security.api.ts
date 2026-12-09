import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export const securityAPI = {
  updateMe: { controllerName: "/users/me", actionName: "ME_UPDATE", requestMethod: RequestMethod.PATCH },
  changePassword: { controllerName: "/users/me/password", actionName: "ME_PASSWORD", requestMethod: RequestMethod.POST },
  sendCode: { controllerName: "/auth/email-verification/send", actionName: "EMAIL_CODE_SEND", requestMethod: RequestMethod.POST },
  confirmCode: { controllerName: "/auth/email-verification/confirm", actionName: "EMAIL_CODE_CONFIRM", requestMethod: RequestMethod.POST },
  getDevices: { controllerName: "/devices", actionName: "MY_DEVICES", requestMethod: RequestMethod.GET },
  signOutDevice: { controllerName: "/devices/{id}/sign-out", actionName: "MY_DEVICE_SIGN_OUT", requestMethod: RequestMethod.POST },
  getHistory: { controllerName: "/devices/login-history", actionName: "MY_LOGIN_HISTORY", requestMethod: RequestMethod.GET },
} satisfies Record<string, ApiDetail>;

export interface Device {
  id: string;
  name: string | null;
  platform: string | null;
  lastIp: string | null;
  lastSeenAt: string | null;
  lastSignInAt: string | null;
  signedIn: boolean;
  current: boolean;
}

export interface LoginEvent {
  id: string;
  eventType: string;
  reason: string | null;
  deviceName: string | null;
  platform: string | null;
  ipAddress: string | null;
  occurredAt: string;
}
