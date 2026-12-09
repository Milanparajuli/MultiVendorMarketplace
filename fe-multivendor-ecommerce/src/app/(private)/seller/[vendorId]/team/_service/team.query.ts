import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ApiDetail, apiRequest } from "@/lib/api-request";
import type { VendorPermission } from "../../../_schema/seller.schema";
import { teamAPI } from "./team.api";

export interface Member {
  id: string;
  userId: string;
  email: string;
  role: "OWNER" | "STAFF";
  permissions: VendorPermission[];
  addedAt: string;
}

export const useMembers = (vendorId: string) =>
  useQuery({
    queryKey: [teamAPI.getMembers.actionName, vendorId],
    queryFn: () => apiRequest<Member[]>({ apiDetails: teamAPI.getMembers, pathParams: { vendorId } }),
    select: (res) => res.data,
  });

export function useTeamMutation<V>(vendorId: string, apiDetails: ApiDetail, toRequest: (v: V) => { pathParams?: Record<string, string>; body?: unknown }) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (v: V) => {
      const { pathParams, body } = toRequest(v);
      return apiRequest({ apiDetails, pathParams: { vendorId, ...pathParams }, body });
    },
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [teamAPI.getMembers.actionName, vendorId] }),
  });
}
