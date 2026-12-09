import type { StoreStatus } from "@/components/shared/store-status";

export { PAYOUT_METHOD, PAYOUT_STATUS } from "@/components/shared/payout";
export { STORE_STATUS } from "@/components/shared/store-status";

export const STORE_TABS: StoreStatus[] = ["PENDING_REVIEW", "NEEDS_INFO", "ACTIVE", "SUSPENDED", "REJECTED", "TERMINATED"];
