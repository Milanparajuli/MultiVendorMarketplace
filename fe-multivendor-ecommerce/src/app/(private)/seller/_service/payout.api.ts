import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export const payoutAPI = {
  getAccounts: { controllerName: "/vendors/{vendorId}/payout-accounts", actionName: "SELLER_PAYOUTS", requestMethod: RequestMethod.GET },
  addAccount: { controllerName: "/vendors/{vendorId}/payout-accounts", actionName: "SELLER_PAYOUT_ADD", requestMethod: RequestMethod.POST },
} satisfies Record<string, ApiDetail>;
