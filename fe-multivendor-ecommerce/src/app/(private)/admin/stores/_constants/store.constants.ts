import type { StatusStyle } from "@/components/shared/status-badge";
import type { StoreStatus } from "../../_schema/admin-shared.schema";
import type { PayoutMethod, PayoutStatus } from "../_schema/store.schema";

export const STORE_STATUS: Record<StoreStatus, StatusStyle> = {
  PENDING_REVIEW: { label: "Waiting for review", tone: "warning" },
  NEEDS_INFO: { label: "Needs information", tone: "info" },
  REJECTED: { label: "Rejected", tone: "danger" },
  ACTIVE: { label: "Active", tone: "success" },
  SUSPENDED: { label: "Suspended", tone: "danger" },
  TERMINATED: { label: "Closed", tone: "neutral" },
};

export const STORE_TABS: StoreStatus[] = ["PENDING_REVIEW", "NEEDS_INFO", "ACTIVE", "SUSPENDED", "REJECTED", "TERMINATED"];

export const PAYOUT_METHOD: Record<PayoutMethod, string> = { BANK_TRANSFER: "Bank account", ESEWA: "eSewa wallet", KHALTI: "Khalti wallet" };

export const PAYOUT_STATUS: Record<PayoutStatus, StatusStyle> = {
  PENDING_VERIFICATION: { label: "To verify", tone: "warning" },
  VERIFIED: { label: "Verified", tone: "success" },
  REJECTED: { label: "Rejected", tone: "danger" },
};
