import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import type { Coupon } from "../_schema/coupon.schema";
import { couponAPI } from "./coupon.api";

export const useCoupons = () =>
  useQuery({
    queryKey: [couponAPI.getCoupons.actionName],
    queryFn: () => apiRequest<Coupon[]>({ apiDetails: couponAPI.getCoupons }),
    select: (res) => res.data,
  });

export const useSaveCoupon = (couponId?: string) => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: Record<string, unknown>) =>
      couponId
        ? apiRequest<Coupon>({ apiDetails: couponAPI.updateCoupon, pathParams: { couponId }, body })
        : apiRequest<Coupon>({ apiDetails: couponAPI.createCoupon, body }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [couponAPI.getCoupons.actionName] }),
  });
};
