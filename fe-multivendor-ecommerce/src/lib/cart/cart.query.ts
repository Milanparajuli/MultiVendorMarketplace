import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef, useSyncExternalStore } from "react";
import { type ApiDetail, apiRequest } from "@/lib/api-request";
import { useAuth } from "@/providers/auth-context";
import { type CartQuote, cartAPI } from "./cart";
import {
  addToGuestCart,
  clearGuestCart,
  getServerGuestCart,
  readGuestCart,
  removeFromGuestCart,
  setGuestQuantity,
  subscribeGuestCart,
} from "./guest-cart";

export const CART_KEY = [cartAPI.getCart.actionName] as const;
const GUEST_KEY = cartAPI.guestQuote.actionName;

const useGuestItems = () => useSyncExternalStore(subscribeGuestCart, readGuestCart, getServerGuestCart);

/**
 * The cart: the account's when signed in, otherwise the one kept in this browser, priced by the API. Both answer
 * in the same shape, so pages do not care which it is.
 */
export function useCart() {
  const { status } = useAuth();
  const guestItems = useGuestItems();
  const account = useQuery({
    queryKey: CART_KEY,
    queryFn: () => apiRequest<CartQuote>({ apiDetails: cartAPI.getCart }),
    select: (res) => res.data,
    enabled: status === "authenticated",
  });
  const guest = useQuery({
    queryKey: [GUEST_KEY, guestItems],
    queryFn: () => apiRequest<CartQuote>({ apiDetails: cartAPI.guestQuote, body: { items: guestItems } }),
    select: (res) => res.data,
    enabled: status === "unauthenticated",
    placeholderData: (previous) => previous,
  });
  return status === "authenticated" ? account : guest;
}

type Change = { variantId: string; quantity: number; priceAtAdd?: number };

/**
 * One cart change. Signed in, the API answers with the new cart, which is stored; signed out, the browser cart
 * changes and the price check follows by itself.
 */
function useCartMutation<V>(apiDetails: ApiDetail, toRequest: (v: V) => { pathParams?: Record<string, string>; body?: unknown }, guest: (v: V) => string, quiet = true) {
  const queryClient = useQueryClient();
  const { status } = useAuth();
  return useMutation({
    mutationFn: async (v: V) => {
      if (status === "authenticated") return apiRequest<CartQuote>({ apiDetails, ...toRequest(v) });
      return { status: true, message: guest(v), data: null as CartQuote | null } as Awaited<ReturnType<typeof apiRequest<CartQuote>>>;
    },
    onSuccess: (res) => {
      if (status !== "authenticated") return;
      if (res.data) queryClient.setQueryData(CART_KEY, res);
      else void queryClient.invalidateQueries({ queryKey: CART_KEY });
    },
    meta: { disableSuccessToast: quiet },
  });
}

export const useAddToCart = () =>
  useCartMutation(cartAPI.add, ({ variantId, quantity }: Change) => ({ body: { variantId, quantity } }), (v) => {
    addToGuestCart(v.variantId, v.quantity, v.priceAtAdd);
    return "Item added to your cart.";
  }, false);
export const useSetCartQuantity = () =>
  useCartMutation(cartAPI.setQuantity, (v: Change) => ({ pathParams: { variantId: v.variantId }, body: { quantity: v.quantity } }), (v) => {
    setGuestQuantity(v.variantId, v.quantity);
    return "Cart updated.";
  });
export const useRemoveFromCart = () =>
  useCartMutation(cartAPI.remove, (variantId: string) => ({ pathParams: { variantId } }), (variantId) => {
    removeFromGuestCart(variantId);
    return "Item removed from your cart.";
  });
export const useClearCart = () =>
  useCartMutation(cartAPI.clear, () => ({}), () => {
    clearGuestCart();
    return "Cart emptied.";
  });

/**
 * Once signed in, moves what was put in the cart while signed out into the account's cart (once), then forgets
 * the browser copy. Mounted once for the whole app.
 */
export function useMergeGuestCart() {
  const { status } = useAuth();
  const queryClient = useQueryClient();
  const items = useGuestItems();
  const running = useRef(false);
  const merge = useMutation({
    mutationFn: (body: { items: typeof items }) => apiRequest<CartQuote>({ apiDetails: cartAPI.merge, body }),
    onSuccess: (res) => {
      clearGuestCart();
      queryClient.setQueryData(CART_KEY, res);
    },
    onSettled: () => {
      running.current = false;
    },
    meta: { disableFailureToast: true },
  });
  const { mutate } = merge;
  useEffect(() => {
    if (status !== "authenticated" || items.length === 0 || running.current) return;
    running.current = true;
    mutate({ items });
  }, [status, items, mutate]);
}
