import type { StatusStyle } from "./status-badge";

export type StoreStatus = "PENDING_REVIEW" | "NEEDS_INFO" | "REJECTED" | "ACTIVE" | "SUSPENDED" | "TERMINATED";

export const STORE_STATUS: Record<StoreStatus, StatusStyle> = {
  PENDING_REVIEW: { label: "Waiting for review", tone: "warning" },
  NEEDS_INFO: { label: "Needs information", tone: "info" },
  REJECTED: { label: "Rejected", tone: "danger" },
  ACTIVE: { label: "Active", tone: "success" },
  SUSPENDED: { label: "Suspended", tone: "danger" },
  TERMINATED: { label: "Closed", tone: "neutral" },
};
