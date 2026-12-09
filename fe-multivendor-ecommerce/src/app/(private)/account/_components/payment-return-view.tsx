"use client";

import { useMutation } from "@tanstack/react-query";
import { Loader2 } from "lucide-react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useRef } from "react";
import { EmptyState } from "@/components/shared/empty-state";
import { Button } from "@/components/ui/button";
import { privateRoutePath } from "@/config/route-paths";
import { apiRequest } from "@/lib/api-request";
import { type CustomerPayment, customerPaymentAPI } from "@/lib/payments/customer-payment";

/**
 * The wallet sent the customer back: pass on what it added to the address (eSewa `data`, Khalti `pidx`) and
 * open the order, which keeps checking until the payment is confirmed.
 */
export function PaymentReturnView({ provider }: { provider: "esewa" | "khalti" }) {
  const router = useRouter();
  const params = useSearchParams();
  const sent = useRef(false);
  const confirm = useMutation({
    mutationFn: () =>
      provider === "esewa"
        ? apiRequest<CustomerPayment>({ apiDetails: customerPaymentAPI.esewaReturn, body: { data: params.get("data") } })
        : apiRequest<CustomerPayment>({ apiDetails: customerPaymentAPI.khaltiReturn, body: { pidx: params.get("pidx"), status: params.get("status"), transactionId: params.get("transaction_id") } }),
    onSuccess: (res) => router.replace(privateRoutePath.account.order(res.data.orderId)),
    meta: { disableSuccessToast: true },
  });
  const valid = provider === "esewa" ? Boolean(params.get("data")) : Boolean(params.get("pidx"));

  useEffect(() => {
    if (valid && !sent.current) {
      sent.current = true;
      confirm.mutate();
    }
  }, [valid, confirm]);

  if (!valid || confirm.isError) {
    return <EmptyState title="We could not read the payment result" description="If money left your wallet, it is matched to your order automatically." action={<Button asChild><Link href={privateRoutePath.account.orders}>Your orders</Link></Button>} />;
  }
  return <p className="flex items-center justify-center gap-2 py-24 text-muted-foreground"><Loader2 className="size-5 animate-spin" /> Confirming your payment…</p>;
}
