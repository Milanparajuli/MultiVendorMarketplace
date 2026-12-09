"use client";

import { Heart } from "lucide-react";
import { Button } from "@/components/ui/button";
import { useToggleWishlist, useWishlistIds } from "@/lib/wishlist/wishlist.query";
import { cn } from "@/lib/utils";

/** Heart to save a product for later. `floating` sits on a product photo. */
export function WishlistButton({ productId, floating, className }: { productId: string; floating?: boolean; className?: string }) {
  const ids = useWishlistIds();
  const { toggle } = useToggleWishlist();
  const saved = ids.data?.has(productId) ?? false;
  return (
    <Button type="button" variant={floating ? "secondary" : "outline"} size={floating ? "icon" : "lg"} aria-pressed={saved}
      aria-label={saved ? "Remove from wishlist" : "Save to wishlist"}
      onClick={(e) => { e.preventDefault(); e.stopPropagation(); toggle(productId, saved); }}
      className={cn(floating && "size-8 rounded-full bg-background/90 shadow-sm backdrop-blur hover:bg-background", className)}>
      <Heart className={cn(saved && "fill-rose-500 text-rose-500")} />
      {!floating && (saved ? "Saved" : "Save")}
    </Button>
  );
}
