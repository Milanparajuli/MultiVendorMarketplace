import type { StatusStyle } from "@/components/shared/status-badge";
import type { LoginEventType } from "../_service/activity.api";

export const EVENT_TYPE: Record<LoginEventType, StatusStyle> = {
  SIGNED_IN: { label: "Signed in", tone: "success" },
  SIGN_IN_FAILED: { label: "Failed sign-in", tone: "danger" },
  SIGNED_OUT: { label: "Signed out", tone: "neutral" },
};
