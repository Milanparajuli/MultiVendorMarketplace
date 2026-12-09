import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import { type CustomerPayment, customerPaymentAPI, type PaymentReport, type StartedPayment } from "@/lib/payments/customer-payment";
import { myOrderKey } from "./customer-order.query";

export const useOrderPayments = (orderId: string, enabled: boolean) =>
  useQuery({
    queryKey: [customerPaymentAPI.getPayments.actionName, orderId],
    queryFn: () => apiRequest<CustomerPayment[]>({ apiDetails: customerPaymentAPI.getPayments, params: { orderId } }),
    select: (res) => res.data,
    enabled,
    refetchInterval: (q) => (q.state.data?.data?.some((p) => p.confirming) ? 4000 : false),
  });

export const usePaymentReports = (orderId: string, enabled: boolean) =>
  useQuery({
    queryKey: [customerPaymentAPI.getReports.actionName, orderId],
    queryFn: () => apiRequest<PaymentReport[]>({ apiDetails: customerPaymentAPI.getReports, params: { orderId } }),
    select: (res) => res.data,
    enabled,
  });

/** Opens the wallet: Khalti by address, eSewa by submitting the signed form it expects. */
export function goToProvider(redirect: StartedPayment["redirect"]) {
  if (redirect.method === "GET") {
    window.location.assign(redirect.url);
    return;
  }
  const form = document.createElement("form");
  form.method = "POST";
  form.action = redirect.url;
  for (const [name, value] of Object.entries(redirect.fields ?? {})) {
    const input = document.createElement("input");
    input.type = "hidden";
    input.name = name;
    input.value = value;
    form.appendChild(input);
  }
  document.body.appendChild(form);
  form.submit();
}

export const useStartPayment = () =>
  useMutation({
    mutationFn: ({ key, ...body }: { orderId: string; provider: "ESEWA" | "KHALTI"; returnUrl: string; key: string }) =>
      apiRequest<StartedPayment>({ apiDetails: customerPaymentAPI.start, body, headers: { "Idempotency-Key": key } }),
    onSuccess: (res) => goToProvider(res.data.redirect),
    meta: { disableSuccessToast: true },
  });

export function useReportPayment(orderId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ body, key }: { body: unknown; key: string }) => apiRequest<PaymentReport>({ apiDetails: customerPaymentAPI.report, body, headers: { "Idempotency-Key": key } }),
    onSuccess: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: [customerPaymentAPI.getReports.actionName, orderId] }),
        queryClient.invalidateQueries({ queryKey: myOrderKey(orderId) }),
      ]),
  });
}
