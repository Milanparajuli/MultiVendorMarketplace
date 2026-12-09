import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ApiDetail, apiRequest } from "@/lib/api-request";
import { useAuth } from "@/providers/auth-context";
import { type CartQuote, cartAPI } from "./cart";

export const CART_KEY = [cartAPI.getCart.actionName] as const;

/** The signed-in user's cart; nothing for visitors (the API keeps carts per account). */
export function useCart() {
  const { status } = useAuth();
  return useQuery({
    queryKey: CART_KEY,
    queryFn: () => apiRequest<CartQuote>({ apiDetails: cartAPI.getCart }),
    select: (res) => res.data,
    enabled: status === "authenticated",
  });
}

/** Cart changes answer with the new cart: store it. Quiet on success (the badge and lines show it). */
function useCartMutation<V>(apiDetails: ApiDetail, toRequest: (v: V) => { pathParams?: Record<string, string>; body?: unknown }, quiet = true) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (v: V) => apiRequest<CartQuote>({ apiDetails, ...toRequest(v) }),
    onSuccess: (res) => {
      if (res.data) queryClient.setQueryData(CART_KEY, res);
      else void queryClient.invalidateQueries({ queryKey: CART_KEY });
    },
    meta: { disableSuccessToast: quiet },
  });
}

export const useAddToCart = () => useCartMutation(cartAPI.add, (v: { variantId: string; quantity: number }) => ({ body: v }), false);
export const useSetCartQuantity = () => useCartMutation(cartAPI.setQuantity, (v: { variantId: string; quantity: number }) => ({ pathParams: { variantId: v.variantId }, body: { quantity: v.quantity } }));
export const useRemoveFromCart = () => useCartMutation(cartAPI.remove, (variantId: string) => ({ pathParams: { variantId } }));
export const useClearCart = () => useCartMutation(cartAPI.clear, () => ({}));
