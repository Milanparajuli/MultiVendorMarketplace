"use client";

import { ShoppingCart, Trash2 } from "lucide-react";
import Link from "next/link";
import { PageHeader } from "@/components/layout/page-header";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { EmptyState } from "@/components/shared/empty-state";
import { ErrorState } from "@/components/shared/error-state";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { ProductThumb } from "@/components/shared/product-thumb";
import { Button } from "@/components/ui/button";
import { publicRoutePath } from "@/config/route-paths";
import { CART_ISSUE, type CartLine, MAX_QUANTITY } from "@/lib/cart/cart";
import { useAuth } from "@/providers/auth-context";
import { useCart, useClearCart, useRemoveFromCart, useSetCartQuantity } from "@/lib/cart/cart.query";
import { formatCurrency } from "@/lib/utils";
import { CartSummary } from "./cart-summary";
import { QuantityStepper } from "./quantity-stepper";

function Line({ line }: { line: CartLine }) {
  const setQuantity = useSetCartQuantity();
  const remove = useRemoveFromCart();
  const busy = setQuantity.isPending || remove.isPending;
  return (
    <li className="flex gap-3 py-4">
      <ProductThumb src={line.imageUrl} alt="" className="size-20 shrink-0" />
      <div className="flex min-w-0 flex-1 flex-col gap-2">
        <div className="flex justify-between gap-3">
          <div className="min-w-0">
            <p className="line-clamp-2 text-sm font-medium">{line.productTitle}</p>
            <p className="text-xs text-muted-foreground">{line.variantName}</p>
          </div>
          <p className="text-sm font-medium tabular-nums">{formatCurrency(line.lineTotal)}</p>
        </div>
        {line.issue && (
          <p className="text-xs text-amber-700 dark:text-amber-400">
            {CART_ISSUE[line.issue]}
            {line.issue === "PRICE_CHANGED" && ` (was ${formatCurrency(line.priceAtAdd)}, now ${formatCurrency(line.unitPrice)})`}
            {line.issue === "INSUFFICIENT_STOCK" && ` (${line.available} left)`}
          </p>
        )}
        <div className="flex items-center justify-between">
          <QuantityStepper value={line.quantity} max={Math.max(1, Math.min(MAX_QUANTITY, line.available || line.quantity))} disabled={busy || line.issue === "UNAVAILABLE"}
            onChange={(quantity) => setQuantity.mutate({ variantId: line.variantId, quantity })} label={`Quantity of ${line.productTitle}`} />
          <Button variant="ghost" size="sm" disabled={busy} onClick={() => remove.mutate(line.variantId)}><Trash2 /> Remove</Button>
        </div>
      </div>
    </li>
  );
}

export function CartView() {
  const { status } = useAuth();
  const cart = useCart();
  const clear = useClearCart();
  if (cart.isLoading) return <PageSkeleton />;
  if (!cart.data) return <ErrorState onRetry={() => void cart.refetch()} />;
  const quote = cart.data;
  if (quote.itemCount === 0) {
    return <EmptyState icon={ShoppingCart} title="Your cart is empty" description="Find something you like." action={<Button asChild><Link href={publicRoutePath.products}>Start shopping</Link></Button>} />;
  }
  return (
    <>
      <PageHeader title="Cart" description={quote.stores.length > 1 ? `From ${quote.stores.length} stores. Each packs and ships its own part.` : undefined}
        actions={<ConfirmDialog trigger={<Button variant="ghost" size="sm">Empty cart</Button>} title="Empty your cart?" description="Every item is removed." confirmLabel="Empty" destructive onConfirm={() => clear.mutate(undefined)} />} />
      <div className="grid gap-6 lg:grid-cols-[minmax(0,2fr)_minmax(0,1fr)]">
        <div className="grid content-start gap-4">
          {quote.stores.map((s) => (
            <section key={s.vendorId} className="rounded-2xl border bg-card px-5 shadow-sm">
              <h2 className="border-b py-3 text-sm font-medium">{s.vendorName}</h2>
              <ul className="divide-y">{s.lines.map((l) => <Line key={l.variantId} line={l} />)}</ul>
            </section>
          ))}
        </div>
        <CartSummary quote={quote}>
          {quote.blocked && <p className="text-sm text-amber-700 dark:text-amber-400">Fix the items marked above to continue.</p>}
          <Button className="w-full" size="lg" disabled={quote.blocked} asChild={!quote.blocked}>
            {quote.blocked ? <span>Checkout</span> : <Link href={status === "authenticated" ? publicRoutePath.checkout : `${publicRoutePath.login}?callbackUrl=${encodeURIComponent(publicRoutePath.checkout)}`}>Checkout</Link>}
          </Button>
          {status === "unauthenticated" && <p className="text-xs text-muted-foreground">Sign in or create an account to check out. Your cart comes with you.</p>}
          <p className="text-xs text-muted-foreground">Have a coupon? Add it at checkout.</p>
        </CartSummary>
      </div>
    </>
  );
}
