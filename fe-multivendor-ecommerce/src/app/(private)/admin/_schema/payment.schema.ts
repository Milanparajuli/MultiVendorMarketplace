/** payment-service staff contracts, shared by the payment pages and the order page (refunds, cash). */

export type ManualMethod = "BANK_TRANSFER" | "QR" | "CASH_ON_DELIVERY";

export interface PaymentRow {
  id: string;
  orderId: string;
  orderNumber: string;
  customerId: string;
  provider: string;
  amount: number;
  status: string;
  paidAmount: number | null;
  providerTxnId: string | null;
  providerStatus: string | null;
  ambiguous: boolean;
  needsReview: boolean;
  reviewReason: string | null;
  expiresAt: string | null;
  nextCheckAt: string | null;
  paidAt: string | null;
  createdAt: string;
}

export interface StaffPayment {
  payment: {
    id: string;
    orderId: string;
    orderNumber: string;
    provider: string;
    amount: number;
    status: string;
    confirming: boolean;
    paidAmount: number | null;
    providerTransactionId: string | null;
    expiresAt: string | null;
    paidAt: string | null;
    createdAt: string;
  };
  customerId: string;
  providerStatus: string | null;
  ambiguous: boolean;
  needsReview: boolean;
  reviewReason: string | null;
  nextCheckAt: string | null;
  lastCheckedAt: string | null;
  checks: number;
  history: { fromStatus: string | null; toStatus: string; source: string; providerStatus: string | null; note: string | null; occurredAt: string }[];
}

export interface ManualPayment {
  id: string;
  orderId: string;
  orderNumber: string;
  customerId?: string;
  method: ManualMethod;
  claimedAmount: number;
  reference: string;
  paidAt: string;
  payerName: string | null;
  proofUrl: string | null;
  note?: string | null;
  status: "SUBMITTED" | "VERIFIED" | "REJECTED";
  verifiedAmount: number | null;
  decisionNote?: string | null;
  decidedAt: string | null;
  recordedByStaff: boolean;
  createdAt: string;
}

export interface Refund {
  id: string;
  orderId: string;
  paymentId: string;
  amount: number;
  reason: string;
  providerReference: string;
  status: "REQUESTED" | "APPROVED" | "REJECTED";
  requestedBy: string;
  decidedBy: string | null;
  decisionNote: string | null;
  decidedAt: string | null;
  createdAt: string;
}

export interface ProviderCredential {
  id: string;
  provider: "ESEWA" | "KHALTI";
  environment: "TEST" | "LIVE";
  merchantCode: string | null;
  secretHint: string;
  version: number;
  active: boolean;
  createdAt: string;
  retiredAt: string | null;
}

export interface PaymentInstructions {
  method: ManualMethod;
  accountName: string;
  bankName: string | null;
  accountNumber: string | null;
  branch: string | null;
  qrImageUrl: string | null;
  note: string | null;
  updatedAt: string;
}
