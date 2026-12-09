import type { VendorPermission } from "../_schema/seller.schema";
import { can } from "../_constants/seller-nav";
import { useMemberships } from "./seller.query";

/** The signed-in user's membership of this store, and a permission check for showing actions. */
export function useMembership(vendorId: string) {
  const mine = useMemberships();
  const membership = mine.data?.find((m) => m.vendorId === vendorId);
  return { membership, can: (p: VendorPermission) => (membership ? can(membership, p) : false), isLoading: mine.isLoading };
}
