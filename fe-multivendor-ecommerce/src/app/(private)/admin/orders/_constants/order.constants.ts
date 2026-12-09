import { ORDER_STATUS, PAYMENT_STATUS } from "@/components/shared/order-status";

export const STATUS_FILTER = [{ value: "ALL", label: "All orders" }, ...Object.entries(ORDER_STATUS).map(([value, s]) => ({ value, label: s.label }))];
export const PAYMENT_FILTER = [{ value: "ALL", label: "Any payment" }, ...Object.entries(PAYMENT_STATUS).map(([value, s]) => ({ value, label: s.label }))];

export const PROOF_TYPES = [
  { value: "COURIER_CONFIRMATION", label: "Courier's confirmation" },
  { value: "RIDER_RECORD", label: "Rider's record" },
  { value: "CUSTOMER_CONFIRMATION", label: "Customer confirmed" },
];

export const FAILURE_REASONS = [
  { value: "CUSTOMER_UNREACHABLE", label: "Customer unreachable" },
  { value: "CUSTOMER_REFUSED", label: "Customer refused" },
  { value: "WRONG_ADDRESS", label: "Wrong address" },
  { value: "DAMAGED_OR_WRONG_ITEM", label: "Damaged or wrong item" },
  { value: "LOST_BY_COURIER", label: "Lost by the courier" },
  { value: "OTHER", label: "Other" },
];

export const COST_BEARERS = [
  { value: "CUSTOMER", label: "Customer" },
  { value: "VENDOR", label: "Store" },
  { value: "COURIER", label: "Courier" },
  { value: "MARKETPLACE", label: "Marketplace" },
];

/** Order numbers look like HB-000123; only a complete one is sent as a filter. */
export const ORDER_NUMBER = /^HB-[0-9]{4,12}$/;
