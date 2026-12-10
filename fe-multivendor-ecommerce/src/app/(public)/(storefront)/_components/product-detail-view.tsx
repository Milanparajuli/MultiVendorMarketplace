"use client";

import { ShoppingCart, Store } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { EmptyState } from "@/components/shared/empty-state";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { ProductThumb } from "@/components/shared/product-thumb";
import { Button } from "@/components/ui/button";
import { publicRoutePath } from "@/config/route-paths";
import { MAX_QUANTITY } from "@/lib/cart/cart";
import { useAddToCart } from "@/lib/cart/cart.query";
import { cn, formatCurrency } from "@/lib/utils";
import { useShopProduct } from "../_service/shop.query";
import { PriceRange } from "@/components/storefront/price";
import { ProductReviewsSection } from "./product-reviews";
import { RatingBadge } from "@/components/shared/stars";
import { WishlistButton } from "@/components/storefront/wishlist-button";
import { QuantityStepper } from "./quantity-stepper";

export function ProductDetailView({ slug }: { slug: string }) {
  const router = useRouter();
  const product = useShopProduct(slug);
  const add = useAddToCart();
  const [picked, setPicked] = useState<string | null>(null);
  const [photo, setPhoto] = useState(0);
  const [quantity, setQuantity] = useState(1);

  if (product.isLoading) return <PageSkeleton />;
  if (!product.data) return <EmptyState title="This product is not available" description="It may have been taken off sale." action={<Button asChild><Link href={publicRoutePath.products}>Keep shopping</Link></Button>} />;
  const p = product.data;
  // A single item is bought under the product's own id, like a one-variant product.
  const options = p.hasVariants ? p.variants : [{ id: p.id, sku: p.sku ?? "", name: "", price: p.minPrice, inStock: p.inStock }];
  const variant = options.find((v) => v.id === picked) ?? options.find((v) => v.inStock) ?? options[0];

  const addToCart = (thenCart: boolean) => {
    if (!variant) return;
    add.mutate({ variantId: variant.id, quantity, priceAtAdd: variant.price }, { onSuccess: () => thenCart && router.push(publicRoutePath.cart) });
  };

  return (
    <>
      <nav className="text-sm text-muted-foreground" aria-label="Breadcrumb">
        <Link href={publicRoutePath.products} className="hover:text-foreground">Shop</Link>
        <span className="mx-1.5">/</span>
        <Link href={`${publicRoutePath.products}?categoryId=${p.category.id}`} className="hover:text-foreground">{p.category.name}</Link>
      </nav>
      <div className="grid gap-6 lg:grid-cols-2 lg:gap-10">
        <div className="flex flex-col gap-3">
          <div className="aspect-square overflow-hidden rounded-3xl border bg-card">
            <ProductThumb src={p.images[photo]} alt={p.title} className="size-full rounded-none object-contain" />
          </div>
          {p.images.length > 1 && (
            <div className="flex gap-2 overflow-x-auto pb-1">
              {p.images.map((src, i) => (
                <button key={src} type="button" onClick={() => setPhoto(i)} aria-label={`Photo ${i + 1}`} aria-pressed={i === photo}
                  className={cn("size-16 shrink-0 overflow-hidden rounded-xl border-2 bg-card", i === photo ? "border-primary" : "border-transparent")}>
                  <ProductThumb src={src} alt="" className="size-full rounded-none object-cover" />
                </button>
              ))}
            </div>
          )}
        </div>

        <div className="flex flex-col gap-5">
          <div className="space-y-2">
            <h1 className="text-2xl font-semibold tracking-tight md:text-3xl">{p.title}</h1>
            <div className="flex flex-wrap items-center gap-x-4 gap-y-1">
              <Link href={publicRoutePath.store(p.vendor.slug)} className="inline-flex items-center gap-1.5 text-sm text-muted-foreground hover:text-primary">
                <Store className="size-4" /> {p.vendor.name}
              </Link>
              {p.ratingCount > 0 && <a href="#reviews" className="hover:underline"><RatingBadge average={p.ratingAverage} count={p.ratingCount} className="text-sm" /></a>}
            </div>
          </div>
          <p className="text-3xl font-semibold tabular-nums">{variant ? formatCurrency(variant.price) : <PriceRange min={p.minPrice} max={p.maxPrice} />}</p>

          {options.length > 1 && (
            <div className="space-y-2">
              <p className="text-sm font-medium">Choose</p>
              <div className="flex flex-wrap gap-2">
                {options.map((v) => (
                  <button key={v.id} type="button" onClick={() => { setPicked(v.id); setQuantity(1); }} aria-pressed={v.id === variant?.id}
                    className={cn("rounded-xl border px-3 py-2 text-sm transition-colors", v.id === variant?.id ? "border-primary bg-primary/5 text-primary" : "bg-card hover:border-foreground/30", !v.inStock && "text-muted-foreground line-through")}>
                    {v.name}
                  </button>
                ))}
              </div>
            </div>
          )}

          {variant?.inStock ? (
            <div className="flex flex-wrap items-center gap-3">
              <QuantityStepper value={quantity} onChange={setQuantity} max={MAX_QUANTITY} />
              <Button size="lg" disabled={add.isPending} onClick={() => addToCart(false)}><ShoppingCart /> Add to cart</Button>
              <Button size="lg" variant="outline" disabled={add.isPending} onClick={() => addToCart(true)}>Buy now</Button>
              <WishlistButton productId={p.id} />
            </div>
          ) : (
            <div className="flex flex-wrap items-center gap-3">
              <p className="rounded-xl bg-muted px-4 py-3 text-sm">{options.length > 1 ? "This option is out of stock. Try another." : "Out of stock right now."}</p>
              <WishlistButton productId={p.id} />
            </div>
          )}

          <section className="space-y-2 border-t pt-5">
            <h2 className="font-medium">About this product</h2>
            <p className="text-sm whitespace-pre-line text-muted-foreground">{p.description}</p>
          </section>
          {p.specifications.length > 0 && (
            <section className="space-y-2">
              <h2 className="font-medium">Specifications</h2>
              <dl className="divide-y rounded-xl border bg-card text-sm">
                {p.specifications.map((s) => (
                  <div key={s.name} className="grid grid-cols-[1fr_2fr] gap-3 px-4 py-2">
                    <dt className="text-muted-foreground">{s.name}</dt>
                    <dd>{s.value}</dd>
                  </div>
                ))}
              </dl>
            </section>
          )}
        </div>
      </div>
      <ProductReviewsSection productId={p.id} productTitle={p.title} />
    </>
  );
}
