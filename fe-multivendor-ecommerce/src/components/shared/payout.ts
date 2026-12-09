import type { StatusStyle } from "./status-badge";

export type PayoutMethod = "BANK_TRANSFER" | "ESEWA" | "KHALTI";
export type PayoutStatus = "PENDING_VERIFICATION" | "VERIFIED" | "REJECTED";

export interface PayoutAccount {
  id: string;
  method: PayoutMethod;
  accountName: string;
  /** Masked, e.g. "••••4821"; reveal to see it whole (audited). */
  accountNumber: string;
  bankName: string | null;
  bankBranch: string | null;
  status: PayoutStatus;
  reviewedAt: string | null;
  rejectionReason: string | null;
  createdAt: string;
}

export const PAYOUT_METHOD: Record<PayoutMethod, string> = { BANK_TRANSFER: "Bank account", ESEWA: "eSewa wallet", KHALTI: "Khalti wallet" };

export const PAYOUT_STATUS: Record<PayoutStatus, StatusStyle> = {
  PENDING_VERIFICATION: { label: "To verify", tone: "warning" },
  VERIFIED: { label: "Verified", tone: "success" },
  REJECTED: { label: "Rejected", tone: "danger" },
};
