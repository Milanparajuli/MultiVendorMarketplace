import type { CartQuote } from "@/lib/cart/cart";
import { formatCurrency } from "@/lib/utils";

/** The money part of a cart or checkout preview. */
export function CartSummary({ quote, children }: { quote: CartQuote; children?: React.ReactNode }) {
  return (
    <section className="h-fit space-y-4 rounded-2xl border bg-card p-5 shadow-sm lg:sticky lg:top-20">
      <h2 className="font-medium">Summary</h2>
      <dl className="space-y-1.5 text-sm">
        <div className="flex justify-between"><dt>Items ({quote.itemCount})</dt><dd className="tabular-nums">{formatCurrency(quote.goodsSubtotal)}</dd></div>
        {quote.discount > 0 && <div className="flex justify-between text-emerald-700 dark:text-emerald-400"><dt>Coupon {quote.couponCode}</dt><dd className="tabular-nums">− {formatCurrency(quote.discount)}</dd></div>}
        <div className="flex justify-between"><dt>Delivery</dt><dd className="tabular-nums">{quote.deliveryCharge > 0 ? formatCurrency(quote.deliveryCharge) : "Free"}</dd></div>
        <div className="flex justify-between border-t pt-2 text-base font-semibold"><dt>Total</dt><dd className="tabular-nums">{formatCurrency(quote.total)}</dd></div>
      </dl>
      {children}
    </section>
  );
}
