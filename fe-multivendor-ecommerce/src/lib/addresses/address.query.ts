import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import { type Address, addressAPI } from "./address";

export const useAddresses = () =>
  useQuery({
    queryKey: [addressAPI.getAddresses.actionName],
    queryFn: () => apiRequest<Address[]>({ apiDetails: addressAPI.getAddresses }),
    select: (res) => res.data,
  });

/** Create (no id), change or delete; the default may move, so the whole list is reloaded. */
export function useSaveAddress(id?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: unknown) =>
      id ? apiRequest<Address>({ apiDetails: addressAPI.update, pathParams: { id }, body }) : apiRequest<Address>({ apiDetails: addressAPI.create, body }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [addressAPI.getAddresses.actionName] }),
  });
}

export function useDeleteAddress() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (id: string) => apiRequest({ apiDetails: addressAPI.remove, pathParams: { id } }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [addressAPI.getAddresses.actionName] }),
  });
}
