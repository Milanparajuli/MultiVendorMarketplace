import { useQuery } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import { useCurrentTenant } from "@/lib/site/use-current-tenant";
import { type CheckoutMethod, customerPaymentAPI, type OnlineMethod, type PayInstructions } from "./customer-payment";

export const usePayInstructions = () =>
  useQuery({
    queryKey: [customerPaymentAPI.getInstructions.actionName],
    queryFn: () => apiRequest<PayInstructions[]>({ apiDetails: customerPaymentAPI.getInstructions }),
    select: (res) => res.data,
    staleTime: 5 * 60_000,
  });

/**
 * The ways a customer can actually pay here: wallets whose merchant keys are set, transfer and QR once their
 * details are published, cash on delivery when the plan has it.
 */
export function useCheckoutMethods() {
  const tenant = useCurrentTenant();
  const online = useQuery({
    queryKey: [customerPaymentAPI.getMethods.actionName],
    queryFn: () => apiRequest<OnlineMethod[]>({ apiDetails: customerPaymentAPI.getMethods }),
    select: (res) => res.data,
    staleTime: 5 * 60_000,
  });
  const instructions = usePayInstructions();
  const methods: CheckoutMethod[] = [
    ...(online.data ?? []).filter((m) => m.available).map((m) => m.provider),
    ...(instructions.data ?? []).map((i) => i.method),
    ...(tenant.data?.features.includes("CASH_ON_DELIVERY") ? (["CASH_ON_DELIVERY"] as const) : []),
  ];
  return { methods, isLoading: tenant.isLoading || online.isLoading || instructions.isLoading };
}
