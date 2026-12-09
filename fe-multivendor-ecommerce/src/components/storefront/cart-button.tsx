"use client";

import { ShoppingCart } from "lucide-react";
import Link from "next/link";
import { Button } from "@/components/ui/button";
import { publicRoutePath } from "@/config/route-paths";
import { useCart } from "@/lib/cart/cart.query";
import { GuestCartSync } from "./guest-cart-sync";

export function CartButton() {
  const cart = useCart();
  const count = cart.data?.itemCount ?? 0;
  return (
    <>
      <GuestCartSync />
      <Button variant="ghost" size="icon" className="relative" asChild>
        <Link
          href={publicRoutePath.cart}
          aria-label={count ? `Cart, ${count} items` : "Cart"}
        >
          <ShoppingCart />
          {count > 0 && (
            <span className="absolute -top-0.5 -right-0.5 flex h-4 min-w-4 items-center justify-center rounded-full bg-primary px-1 text-[10px] font-semibold text-primary-foreground">
              {count > 99 ? "99+" : count}
            </span>
          )}
        </Link>
      </Button>
    </>
  );
}
