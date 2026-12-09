export type { PayoutAccount, PayoutMethod, PayoutStatus } from "@/components/shared/payout";
import type { StoreStatus } from "../../_schema/admin-shared.schema";



export interface StoreStatusChange {
  fromStatus: StoreStatus | null;
  toStatus: StoreStatus;
  reason: string | null;
  actor: string | null;
  occurredAt: string;
}

export type ReviewDecision = "APPROVE" | "REQUEST_INFO" | "REJECT";
