import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import type { StoreDetail } from "../../_schema/admin-shared.schema";
import { adminSharedAPI } from "../../_service/admin-shared.api";
import { storeKey } from "../../_service/admin-shared.query";
import type { PayoutAccount, ReviewDecision, StoreStatusChange } from "../_schema/store.schema";
import { storeAPI } from "./store.api";

export const useStoreHistory = (vendorId: string) =>
  useQuery({
    queryKey: [storeAPI.getHistory.actionName, vendorId],
    queryFn: () => apiRequest<StoreStatusChange[]>({ apiDetails: storeAPI.getHistory, pathParams: { vendorId } }),
    select: (res) => res.data,
  });

export const usePayoutAccounts = (vendorId: string, enabled: boolean) =>
  useQuery({
    queryKey: [storeAPI.getPayoutAccounts.actionName, vendorId],
    queryFn: () => apiRequest<PayoutAccount[]>({ apiDetails: storeAPI.getPayoutAccounts, pathParams: { vendorId } }),
    select: (res) => res.data,
    enabled,
  });

/** Status changes answer with the whole store: keep it, and refresh its history and the lists. */
export const useStoreAction = (vendorId: string) => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ action, reason, decision }: { action: "review" | "suspend" | "reinstate" | "terminate"; reason?: string; decision?: ReviewDecision }) =>
      apiRequest<StoreDetail>({ apiDetails: storeAPI[action], pathParams: { vendorId }, body: action === "review" ? { decision, reason: reason || null } : { reason } }),
    onSuccess: (res) => {
      queryClient.setQueryData(storeKey(vendorId), res);
      void queryClient.invalidateQueries({ queryKey: [storeAPI.getHistory.actionName, vendorId] });
      void queryClient.invalidateQueries({ queryKey: [adminSharedAPI.getStores.actionName] });
    },
  });
};

export const usePayoutAction = (vendorId: string) => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ action, accountId, reason }: { action: "verifyPayout" | "rejectPayout"; accountId: string; reason?: string }) =>
      apiRequest<PayoutAccount>({ apiDetails: storeAPI[action], pathParams: { vendorId, accountId }, body: reason === undefined ? undefined : { reason } }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [storeAPI.getPayoutAccounts.actionName, vendorId] }),
  });
};

/** Audited on the server; the number is kept only in the component that asked, never in the cache. */
export const useRevealPayout = (vendorId: string) =>
  useMutation({
    mutationFn: (accountId: string) => apiRequest<{ accountNumber: string }>({ apiDetails: storeAPI.revealPayout, pathParams: { vendorId, accountId } }),
    meta: { disableSuccessToast: true },
  });
