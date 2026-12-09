import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import type { Account, AccountDevice, AccountListParams, CreateAccountInput, RolesChangeInput } from "../_schema/staff.schema";
import { staffAPI } from "./staff.api";

export const useAccounts = (params: AccountListParams) =>
  useQuery({
    queryKey: [staffAPI.getAccounts.actionName, params],
    queryFn: ({ signal }) => apiRequest<PaginatedResponse<Account>>({ apiDetails: staffAPI.getAccounts, params: { ...params }, signal }),
    select: (res) => res.data,
    placeholderData: keepPreviousData,
  });

export const useAccountDevices = (userId: string | null) =>
  useQuery({
    queryKey: [staffAPI.getDevices.actionName, userId],
    queryFn: () => apiRequest<AccountDevice[]>({ apiDetails: staffAPI.getDevices, pathParams: { userId: userId ?? "" } }),
    select: (res) => res.data,
    enabled: userId !== null,
  });

function useAccountMutation<V>(fn: (vars: V) => Promise<unknown>) {
  const queryClient = useQueryClient();
  return useMutation({ mutationFn: fn, onSuccess: () => queryClient.invalidateQueries({ queryKey: [staffAPI.getAccounts.actionName] }) });
}

export const useCreateAccount = () =>
  useAccountMutation((body: CreateAccountInput) =>
    apiRequest<Account>({ apiDetails: staffAPI.createAccount, body: { ...body, phone: body.phone || null } }));

export const useSetRoles = () =>
  useAccountMutation(({ id, ...body }: RolesChangeInput & { id: string }) => apiRequest<Account>({ apiDetails: staffAPI.setRoles, pathParams: { id }, body }));

export const useSetStatus = () =>
  useAccountMutation(({ id, ...body }: { id: string; status: Account["status"]; reason: string }) =>
    apiRequest<Account>({ apiDetails: staffAPI.setStatus, pathParams: { id }, body }));
