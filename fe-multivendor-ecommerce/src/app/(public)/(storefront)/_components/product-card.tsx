import Link from "next/link";
import { ProductThumb } from "@/components/shared/product-thumb";
import { publicRoutePath } from "@/config/route-paths";
import type { ProductCard as Card } from "../_schema/shop.schema";
import { PriceRange } from "./price";

export function ProductCard({ product, showStore = true }: { product: Card; showStore?: boolean }) {
  return (
    <Link href={publicRoutePath.product(product.slug)} className="group flex flex-col overflow-hidden rounded-2xl border bg-card shadow-sm transition-shadow hover:shadow-md">
      <div className="relative aspect-square overflow-hidden bg-muted">
        <ProductThumb src={product.imageUrl} alt={product.title} className="size-full rounded-none object-cover transition-transform duration-300 group-hover:scale-[1.03]" />
        {!product.inStock && <span className="absolute top-2 left-2 rounded-full bg-background/90 px-2 py-0.5 text-xs font-medium">Out of stock</span>}
      </div>
      <div className="flex flex-1 flex-col gap-1 p-3">
        <p className="line-clamp-2 text-sm font-medium">{product.title}</p>
        {showStore && <p className="truncate text-xs text-muted-foreground">{product.vendorName}</p>}
        <PriceRange min={product.minPrice} max={product.maxPrice} className="mt-auto pt-1 text-sm font-semibold tabular-nums" />
      </div>
    </Link>
  );
}
