"use client";

import { useMergeGuestCart } from "@/lib/cart/cart.query";

/** Moves a signed-out shopper's cart into their account as soon as they sign in. Renders nothing. */
export function GuestCartSync() {
  useMergeGuestCart();
  return null;
}
