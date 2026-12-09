import type { StatusStyle } from "./status-badge";

export type LoginEventType = "SIGNED_IN" | "SIGN_IN_FAILED" | "SIGNED_OUT";

/** Sign-in history entries, shared by the back office's activity page and a user's own security page. */
export const LOGIN_EVENT: Record<LoginEventType, StatusStyle> = {
  SIGNED_IN: { label: "Signed in", tone: "success" },
  SIGN_IN_FAILED: { label: "Failed sign-in", tone: "danger" },
  SIGNED_OUT: { label: "Signed out", tone: "neutral" },
};
