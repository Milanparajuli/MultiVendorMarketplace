import type { StoreStatus } from "../../_schema/admin-shared.schema";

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

export interface StoreStatusChange {
  fromStatus: StoreStatus | null;
  toStatus: StoreStatus;
  reason: string | null;
  actor: string | null;
  occurredAt: string;
}

export type ReviewDecision = "APPROVE" | "REQUEST_INFO" | "REJECT";
