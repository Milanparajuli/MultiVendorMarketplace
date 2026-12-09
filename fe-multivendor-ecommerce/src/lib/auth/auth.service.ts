import { type ApiDetail, apiRequest, RequestMethod } from "@/lib/api-request";
import type { SessionUser } from "./session-user";

export const sessionAPI = {
  me: { controllerName: "/users/me", actionName: "SESSION_ME", requestMethod: RequestMethod.GET },
  logout: { controllerName: "/auth/logout", actionName: "SESSION_LOGOUT", requestMethod: RequestMethod.POST },
} satisfies Record<string, ApiDetail>;

export const SESSION_QUERY_KEY = [sessionAPI.me.actionName] as const;

/** True when this browser has a session on this site (a readable hint cookie; the tokens themselves are httpOnly). */
export function hasSessionHint(): boolean {
  return typeof document !== "undefined" && document.cookie.split("; ").some((c) => c === "mvm_s=1");
}

export const authService = {
  me: () => apiRequest<SessionUser>({ apiDetails: sessionAPI.me }),
  /** Ends the session on the server and clears the cookies; never fails from the caller's point of view. */
  logout: async (): Promise<void> => {
    try {
      await apiRequest<null>({ apiDetails: sessionAPI.logout });
    } catch {
      // Already signed out or offline: the cookies are cleared by the response or expire on their own.
    }
  },
};
