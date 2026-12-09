"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { MapPin, Plus } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { AddressDialog } from "@/components/addresses/address-dialog";
import { PageHeader } from "@/components/layout/page-header";
import { EmptyState } from "@/components/shared/empty-state";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Skeleton } from "@/components/ui/skeleton";
import { privateRoutePath, publicRoutePath } from "@/config/route-paths";
import { type Address, formatAddress } from "@/lib/addresses/address";
import { useAddresses } from "@/lib/addresses/address.query";
import { apiRequest, isHttpException, RequestMethod } from "@/lib/api-request";
import { type CartQuote, cartAPI } from "@/lib/cart/cart";
import { CART_KEY } from "@/lib/cart/cart.query";
import type { OrderView } from "@/lib/orders/order.types";
import { type CheckoutMethod, METHOD_LABEL } from "@/lib/payments/customer-payment";
import { useCheckoutMethods } from "@/lib/payments/customer-payment.query";
import { cn } from "@/lib/utils";
import { CartSummary } from "./cart-summary";

const COUPON = /^[A-Za-z0-9][A-Za-z0-9_-]{2,29}$/;
const placeOrderAPI = { controllerName: "/orders", actionName: "ORDER_PLACE", requestMethod: RequestMethod.POST };
const previewKey = (coupon: string | null) => [cartAPI.preview.actionName, coupon] as const;
const preview = (coupon: string | null) => apiRequest<CartQuote>({ apiDetails: cartAPI.preview, body: { couponCode: coupon } }).then((r) => r.data);

function Choice({ selected, onSelect, children }: { selected: boolean; onSelect: () => void; children: React.ReactNode }) {
  return (
    <button type="button" role="radio" aria-checked={selected} onClick={onSelect}
      className={cn("flex w-full items-start gap-3 rounded-xl border p-4 text-left transition-colors", selected ? "border-primary bg-primary/5" : "bg-card hover:border-foreground/30")}>
      <span className={cn("mt-0.5 flex size-4 shrink-0 items-center justify-center rounded-full border", selected && "border-primary")}>
        {selected && <span className="size-2 rounded-full bg-primary" />}
      </span>
      <span className="min-w-0 flex-1">{children}</span>
    </button>
  );
}

function Step({ n, title, children }: { n: number; title: string; children: React.ReactNode }) {
  return (
    <section className="space-y-3 rounded-2xl border bg-card p-5 shadow-sm">
      <h2 className="flex items-center gap-2 font-medium">
        <span className="flex size-6 items-center justify-center rounded-full bg-primary text-xs text-primary-foreground">{n}</span>{title}
      </h2>
      {children}
    </section>
  );
}

export function CheckoutView() {
  const router = useRouter();
  const queryClient = useQueryClient();
  const addresses = useAddresses();
  const { methods, isLoading: methodsLoading } = useCheckoutMethods();
  const [addressId, setAddressId] = useState<string | null>(null);
  const [method, setMethod] = useState<CheckoutMethod | null>(null);
  const [addingAddress, setAddingAddress] = useState(false);
  const [couponInput, setCouponInput] = useState("");
  const [coupon, setCoupon] = useState<string | null>(null);
  const [couponError, setCouponError] = useState<string | null>(null);
  const [checkoutId, setCheckoutId] = useState(() => crypto.randomUUID());

  const quote = useQuery({ queryKey: previewKey(coupon), queryFn: () => preview(coupon) });
  const chosenAddress = addresses.data?.find((a) => a.id === addressId) ?? addresses.data?.find((a) => a.isDefault) ?? addresses.data?.[0];
  const chosenMethod = method && methods.includes(method) ? method : methods[0];

  const applyCoupon = async () => {
    const code = couponInput.trim().toUpperCase();
    if (!COUPON.test(code)) return setCouponError("Enter the code as written, e.g. DASHAIN10");
    try {
      await queryClient.fetchQuery({ queryKey: previewKey(code), queryFn: () => preview(code), meta: { disableFailureToast: true } });
      setCoupon(code);
      setCouponError(null);
    } catch (e) {
      setCouponError(isHttpException(e) ? e.message : "That coupon cannot be used.");
    }
  };

  const place = useMutation({
    mutationFn: (body: unknown) => apiRequest<OrderView>({ apiDetails: placeOrderAPI, body }),
    onSuccess: (res) => {
      void queryClient.invalidateQueries({ queryKey: CART_KEY });
      router.replace(`${privateRoutePath.account.order(res.data.id)}?placed=1`);
    },
    onError: (e) => {
      // A definite refusal (e.g. the price changed): show the new total and use a new attempt id. A lost answer
      // keeps the id, so trying again returns the order if it was in fact placed.
      if (isHttpException(e) && e.status >= 400 && e.status < 500) {
        setCheckoutId(crypto.randomUUID());
        void quote.refetch();
        void queryClient.invalidateQueries({ queryKey: CART_KEY });
      }
    },
  });

  if (quote.isLoading || addresses.isLoading) return <PageSkeleton />;
  if (!quote.data || quote.data.itemCount === 0) {
    return <EmptyState title="Nothing to check out" description="Your cart is empty." action={<Button asChild><Link href={publicRoutePath.products}>Start shopping</Link></Button>} />;
  }
  const q = quote.data;
  const canPlace = Boolean(chosenAddress && chosenMethod && !q.blocked && !place.isPending);

  return (
    <>
      <PageHeader title="Checkout" />
      <div className="grid gap-6 lg:grid-cols-[minmax(0,2fr)_minmax(0,1fr)]">
        <div className="grid content-start gap-4">
          <Step n={1} title="Deliver to">
            <div className="grid gap-2" role="radiogroup" aria-label="Delivery address">
              {addresses.data?.map((a: Address) => (
                <Choice key={a.id} selected={a.id === chosenAddress?.id} onSelect={() => setAddressId(a.id)}>
                  <span className="block text-sm font-medium">{a.recipientName} · {a.phone}{a.label ? <span className="ml-2 text-xs text-muted-foreground">{a.label}</span> : null}</span>
                  <span className="block text-sm text-muted-foreground">{formatAddress(a)}{a.landmark ? ` (near ${a.landmark})` : ""}</span>
                </Choice>
              ))}
            </div>
            {addresses.data?.length === 0 && <p className="flex items-center gap-2 text-sm text-muted-foreground"><MapPin className="size-4" /> Add where we should deliver.</p>}
            <Button variant="outline" size="sm" onClick={() => setAddingAddress(true)}><Plus /> Add address</Button>
          </Step>

          <Step n={2} title="Pay with">
            {methodsLoading ? <Skeleton className="h-20" /> : methods.length === 0 ? (
              <p className="text-sm text-muted-foreground">No payment method is open right now. Please try again later.</p>
            ) : (
              <div className="grid gap-2" role="radiogroup" aria-label="Payment method">
                {methods.map((m) => (
                  <Choice key={m} selected={m === chosenMethod} onSelect={() => setMethod(m)}>
                    <span className="block text-sm font-medium">{METHOD_LABEL[m].label}</span>
                    <span className="block text-sm text-muted-foreground">{METHOD_LABEL[m].help}</span>
                  </Choice>
                ))}
              </div>
            )}
          </Step>

          <Step n={3} title="Coupon">
            {coupon ? (
              <div className="flex items-center justify-between rounded-xl bg-emerald-500/10 px-4 py-3 text-sm">
                <span><span className="font-mono font-medium">{coupon}</span> applied</span>
                <Button variant="ghost" size="sm" onClick={() => { setCoupon(null); setCouponInput(""); }}>Remove</Button>
              </div>
            ) : (
              <form className="flex gap-2" onSubmit={(e) => { e.preventDefault(); void applyCoupon(); }}>
                <Input value={couponInput} onChange={(e) => { setCouponInput(e.target.value); setCouponError(null); }} placeholder="Code" maxLength={30} aria-label="Coupon code" aria-invalid={Boolean(couponError)} className="max-w-xs uppercase" />
                <Button type="submit" variant="outline">Apply</Button>
              </form>
            )}
            {couponError && <p className="text-sm text-destructive">{couponError}</p>}
          </Step>
        </div>

        <CartSummary quote={q}>
          <ul className="space-y-1 border-t pt-3 text-xs text-muted-foreground">
            {q.stores.map((s) => <li key={s.vendorId}>{s.vendorName}: {s.lines.reduce((n, l) => n + l.quantity, 0)} item(s)</li>)}
          </ul>
          {q.blocked && <p className="text-sm text-amber-700 dark:text-amber-400">Some items need attention. <Link className="underline" href={publicRoutePath.cart}>Review your cart</Link>.</p>}
          <Button className="w-full" size="lg" disabled={!canPlace}
            onClick={() => chosenAddress && chosenMethod && place.mutate({ checkoutId, addressId: chosenAddress.id, paymentMethod: chosenMethod, couponCode: coupon, expectedTotal: q.total })}>
            {place.isPending ? "Placing order…" : "Place order"}
          </Button>
          <p className="text-xs text-muted-foreground">Each store confirms its part. You can cancel anything not yet shipped.</p>
        </CartSummary>
      </div>
      {addingAddress && <AddressDialog onClose={() => setAddingAddress(false)} onSaved={(a) => setAddressId(a.id)} />}
    </>
  );
}
