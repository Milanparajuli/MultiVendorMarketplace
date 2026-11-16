"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { initApiRequest } from "@/lib/api-request";
import type { IAddToCartPayload, ICart } from "../schema/cart.interface";
import { cartAPI } from "./cart.api";

export const useGetCart = () =>
  useQuery({
    queryKey: [cartAPI.getCart.actionName],
    queryFn: ({ signal }) => initApiRequest<ICart>({ apiDetails: cartAPI.getCart, signal }),
    select: (response) => response.data,
  });

export const useAddToCart = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: IAddToCartPayload) => initApiRequest<ICart>({
      apiDetails: cartAPI.addToCart,
      requestData: { productKey: payload.productKey, quantity: payload.quantity },
    }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [cartAPI.getCart.actionName] }),
  });
};
