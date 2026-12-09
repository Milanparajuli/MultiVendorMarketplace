import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export type CheckoutMethod = "ESEWA" | "KHALTI" | "BANK_TRANSFER" | "QR" | "CASH_ON_DELIVERY";

export interface OnlineMethod {
  provider: "ESEWA" | "KHALTI";
  name: string;
  /** The marketplace has its merchant keys set: customers can pay with it. */
  available: boolean;
}

export interface PayInstructions {
  method: "BANK_TRANSFER" | "QR";
  accountName: string;
  bankName: string | null;
  accountNumber: string | null;
  branch: string | null;
  qrImageUrl: string | null;
  note: string | null;
}

export interface CustomerPayment {
  id: string;
  orderId: string;
  orderNumber: string;
  provider: "ESEWA" | "KHALTI";
  amount: number;
  status: string;
  /** Not known yet: show "confirming" and poll. */
  confirming: boolean;
  paidAmount: number | null;
  paidAt: string | null;
  createdAt: string;
}

export interface PaymentReport {
  id: string;
  method: "BANK_TRANSFER" | "QR" | "CASH_ON_DELIVERY";
  claimedAmount: number;
  reference: string;
  paidAt: string;
  status: "SUBMITTED" | "VERIFIED" | "REJECTED";
  verifiedAmount: number | null;
  decisionNote: string | null;
  recordedByStaff: boolean;
  createdAt: string;
}

export interface StartedPayment {
  payment: CustomerPayment;
  /** POST: submit a form of `fields` to `url` (eSewa); GET: open `url` (Khalti). */
  redirect: { method: "GET" | "POST"; url: string; fields: Record<string, string> | null };
}

export const METHOD_LABEL: Record<CheckoutMethod, { label: string; help: string }> = {
  ESEWA: { label: "eSewa", help: "Pay from your eSewa wallet now." },
  KHALTI: { label: "Khalti", help: "Pay from your Khalti wallet now." },
  BANK_TRANSFER: { label: "Bank transfer", help: "Transfer to the marketplace's account, then tell us the reference." },
  QR: { label: "QR payment", help: "Scan the marketplace's QR in your banking or wallet app, then tell us the trace id." },
  CASH_ON_DELIVERY: { label: "Cash on delivery", help: "Pay the courier when your parcel arrives." },
};

export const customerPaymentAPI = {
  getMethods: { controllerName: "/payments/methods", actionName: "PAY_METHODS", requestMethod: RequestMethod.GET },
  getInstructions: { controllerName: "/payments/manual/instructions", actionName: "PAY_INSTRUCTIONS", requestMethod: RequestMethod.GET },
  getPayments: { controllerName: "/payments", actionName: "PAY_ONLINE", requestMethod: RequestMethod.GET },
  getPayment: { controllerName: "/payments/{paymentId}", actionName: "PAY_ONE", requestMethod: RequestMethod.GET },
  start: { controllerName: "/payments", actionName: "PAY_START", requestMethod: RequestMethod.POST },
  verify: { controllerName: "/payments/{paymentId}/verify", actionName: "PAY_VERIFY", requestMethod: RequestMethod.POST },
  esewaReturn: { controllerName: "/payments/esewa/return", actionName: "PAY_ESEWA_RETURN", requestMethod: RequestMethod.POST },
  khaltiReturn: { controllerName: "/payments/khalti/return", actionName: "PAY_KHALTI_RETURN", requestMethod: RequestMethod.POST },
  getReports: { controllerName: "/payments/manual", actionName: "PAY_REPORTS", requestMethod: RequestMethod.GET },
  report: { controllerName: "/payments/manual", actionName: "PAY_REPORT", requestMethod: RequestMethod.POST },
} satisfies Record<string, ApiDetail>;
