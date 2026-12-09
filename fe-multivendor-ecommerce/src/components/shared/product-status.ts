import type { StatusStyle } from "./status-badge";

/** Listing states, shared by product review and the seller's products. */
export const PRODUCT_STATUS: Record<string, StatusStyle> = {
  DRAFT: { label: "Draft", tone: "neutral" },
  PENDING_APPROVAL: { label: "Waiting for review", tone: "warning" },
  ACTIVE: { label: "Live", tone: "success" },
  REJECTED: { label: "Rejected", tone: "danger" },
  HIDDEN: { label: "Hidden", tone: "neutral" },
  REMOVED: { label: "Removed", tone: "danger" },
};
