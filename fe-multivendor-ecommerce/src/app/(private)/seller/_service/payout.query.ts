import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import type { PayoutAccount } from "@/components/shared/payout";
import { payoutAPI } from "./payout.api";

export const usePayoutAccounts = (vendorId: string, enabled = true) =>
  useQuery({
    queryKey: [payoutAPI.getAccounts.actionName, vendorId],
    queryFn: () => apiRequest<PayoutAccount[]>({ apiDetails: payoutAPI.getAccounts, pathParams: { vendorId } }),
    select: (res) => res.data,
    enabled,
  });

export const useAddPayoutAccount = (vendorId: string) => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: unknown) => apiRequest<PayoutAccount>({ apiDetails: payoutAPI.addAccount, pathParams: { vendorId }, body }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [payoutAPI.getAccounts.actionName, vendorId] }),
  });
};
