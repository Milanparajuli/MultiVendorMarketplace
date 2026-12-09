import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useRouter } from "next/navigation";
import { type ApiDetail, apiRequest } from "@/lib/api-request";
import type { Membership, Vendor } from "../_schema/seller.schema";
import { sellerAPI } from "./seller.api";

export const vendorKey = (vendorId: string) => [sellerAPI.getVendor.actionName, vendorId] as const;

export const useMemberships = () =>
  useQuery({
    queryKey: [sellerAPI.getMine.actionName],
    queryFn: () => apiRequest<Membership[]>({ apiDetails: sellerAPI.getMine }),
    select: (res) => res.data,
  });

export const useVendor = (vendorId: string) =>
  useQuery({
    queryKey: vendorKey(vendorId),
    queryFn: () => apiRequest<Vendor>({ apiDetails: sellerAPI.getVendor, pathParams: { vendorId } }),
    select: (res) => res.data,
  });

export const useApply = () =>
  useMutation({ mutationFn: (body: unknown) => apiRequest<Vendor>({ apiDetails: sellerAPI.apply, body }) });

/**
 * A change to the store record. Stores the answer, and refreshes the server-rendered layout too: the sidebar
 * shows the store's name and its status decides which pages are open.
 */
export function useVendorMutation<V>(vendorId: string, apiDetails: ApiDetail, toBody: (v: V) => unknown) {
  const queryClient = useQueryClient();
  const router = useRouter();
  return useMutation({
    mutationFn: (v: V) => apiRequest<Vendor>({ apiDetails, pathParams: { vendorId }, body: toBody(v) }),
    onSuccess: (res) => {
      queryClient.setQueryData(vendorKey(vendorId), res);
      void queryClient.invalidateQueries({ queryKey: [sellerAPI.getMine.actionName] });
      router.refresh();
    },
  });
}
