import type { StatusStyle } from "@/components/shared/status-badge";

export const ONLINE_STATUS: Record<string, StatusStyle> = {
  INITIATED: { label: "Started", tone: "neutral" },
  PENDING: { label: "Confirming", tone: "info" },
  PAID: { label: "Paid", tone: "success" },
  FAILED: { label: "Failed", tone: "danger" },
  EXPIRED: { label: "Expired", tone: "neutral" },
  CANCELLED: { label: "Cancelled", tone: "neutral" },
  SUPERSEDED: { label: "Replaced", tone: "neutral" },
};

export const MANUAL_STATUS: Record<string, StatusStyle> = {
  SUBMITTED: { label: "To check", tone: "warning" },
  VERIFIED: { label: "Verified", tone: "success" },
  REJECTED: { label: "Rejected", tone: "danger" },
};

export const REFUND_STATUS: Record<string, StatusStyle> = {
  REQUESTED: { label: "Waiting for approval", tone: "warning" },
  APPROVED: { label: "Approved", tone: "success" },
  REJECTED: { label: "Rejected", tone: "neutral" },
};

export const MANUAL_METHOD_LABEL: Record<string, string> = { BANK_TRANSFER: "Bank transfer", QR: "QR payment", CASH_ON_DELIVERY: "Cash" };
