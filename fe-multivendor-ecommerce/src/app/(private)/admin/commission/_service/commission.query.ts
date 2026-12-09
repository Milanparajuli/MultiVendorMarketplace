import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import type { CommissionRule, RuleState } from "../_schema/commission.schema";
import { commissionAPI } from "./commission.api";

export const useCommissionRules = (params: { state?: RuleState; page: number }) =>
  useQuery({
    queryKey: [commissionAPI.getRules.actionName, params],
    queryFn: ({ signal }) => apiRequest<PaginatedResponse<CommissionRule>>({ apiDetails: commissionAPI.getRules, params: { ...params, size: 20 }, signal }),
    select: (res) => res.data,
    placeholderData: keepPreviousData,
  });

const useRuleMutation = <V,>(fn: (v: V) => Promise<unknown>) => {
  const queryClient = useQueryClient();
  return useMutation({ mutationFn: fn, onSuccess: () => queryClient.invalidateQueries({ queryKey: [commissionAPI.getRules.actionName] }) });
};

export interface RuleBody {
  vendorId: string | null;
  categoryId: string | null;
  rateBps: number;
  startsAt: string | null;
  endsAt: string | null;
  note: string | null;
}

export const useCreateRule = () => useRuleMutation((body: RuleBody) => apiRequest({ apiDetails: commissionAPI.createRule, body }));
export const useEndRule = () => useRuleMutation((ruleId: string) => apiRequest<null>({ apiDetails: commissionAPI.endRule, pathParams: { ruleId } }));
