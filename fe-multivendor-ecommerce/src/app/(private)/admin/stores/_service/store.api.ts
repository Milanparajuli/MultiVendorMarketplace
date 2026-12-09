import { type ApiDetail, RequestMethod } from "@/lib/api-request";

const v = "/admin/vendors/{vendorId}";
const acct = `${v}/payout-accounts/{accountId}`;

export const storeAPI = {
  getHistory: { controllerName: `${v}/status-history`, actionName: "ADMIN_STORE_HISTORY", requestMethod: RequestMethod.GET },
  review: { controllerName: `${v}/review`, actionName: "ADMIN_STORE_REVIEW", requestMethod: RequestMethod.POST },
  suspend: { controllerName: `${v}/suspend`, actionName: "ADMIN_STORE_SUSPEND", requestMethod: RequestMethod.POST },
  reinstate: { controllerName: `${v}/reinstate`, actionName: "ADMIN_STORE_REINSTATE", requestMethod: RequestMethod.POST },
  terminate: { controllerName: `${v}/terminate`, actionName: "ADMIN_STORE_TERMINATE", requestMethod: RequestMethod.POST },
  getPayoutAccounts: { controllerName: `${v}/payout-accounts`, actionName: "ADMIN_STORE_PAYOUTS", requestMethod: RequestMethod.GET },
  verifyPayout: { controllerName: `${acct}/verify`, actionName: "ADMIN_STORE_PAYOUT_VERIFY", requestMethod: RequestMethod.POST },
  rejectPayout: { controllerName: `${acct}/reject`, actionName: "ADMIN_STORE_PAYOUT_REJECT", requestMethod: RequestMethod.POST },
  revealPayout: { controllerName: `${acct}/reveal`, actionName: "ADMIN_STORE_PAYOUT_REVEAL", requestMethod: RequestMethod.POST },
} satisfies Record<string, ApiDetail>;
