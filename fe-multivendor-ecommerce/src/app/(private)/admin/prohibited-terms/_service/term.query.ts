import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import { type ProhibitedTerm, termAPI } from "./term.api";

export const useTerms = () =>
  useQuery({
    queryKey: [termAPI.getTerms.actionName],
    queryFn: () => apiRequest<ProhibitedTerm[]>({ apiDetails: termAPI.getTerms }),
    select: (res) => [...res.data].sort((a, b) => a.term.localeCompare(b.term)),
  });

const useTermMutation = <V,>(fn: (v: V) => Promise<unknown>) => {
  const queryClient = useQueryClient();
  return useMutation({ mutationFn: fn, onSuccess: () => queryClient.invalidateQueries({ queryKey: [termAPI.getTerms.actionName] }) });
};

export const useAddTerm = () => useTermMutation((term: string) => apiRequest<ProhibitedTerm>({ apiDetails: termAPI.addTerm, body: { term } }));
export const useRemoveTerm = () => useTermMutation((termId: string) => apiRequest<null>({ apiDetails: termAPI.removeTerm, pathParams: { termId } }));
