import { Store } from "lucide-react";
import Link from "next/link";
import { Suspense } from "react";
import { ThemeToggle } from "@/components/layout/theme-toggle";
import { publicRoutePath } from "@/config/route-paths";
import { CartButton } from "./cart-button";
import { StoreSearch } from "./store-search";
import { StoreUserMenu } from "./store-user-menu";

/** The shop's top bar: name, search, browse links, cart and account. Shared by the shop and the account pages. */
export function StoreHeader({ brand }: { brand: string }) {
  return (
    <header className="sticky top-0 z-30 border-b bg-background/85 backdrop-blur">
      <div className="mx-auto flex h-16 max-w-7xl items-center gap-3 px-4 md:gap-6 md:px-6">
        <Link href={publicRoutePath.home} className="flex shrink-0 items-center gap-2 font-semibold">
          <span className="flex size-8 items-center justify-center rounded-lg bg-primary text-primary-foreground"><Store className="size-4" /></span>
          <span className="hidden max-w-40 truncate sm:inline">{brand}</span>
        </Link>
        <nav className="hidden items-center gap-4 text-sm text-muted-foreground md:flex">
          <Link href={publicRoutePath.products} className="hover:text-foreground">Shop</Link>
          <Link href={publicRoutePath.stores} className="hover:text-foreground">Stores</Link>
        </nav>
        <Suspense><StoreSearch className="min-w-0 flex-1 md:max-w-md" /></Suspense>
        <div className="ml-auto flex items-center gap-1">
          <ThemeToggle />
          <CartButton />
          <StoreUserMenu />
        </div>
      </div>
    </header>
  );
}

export function StoreFooter({ brand }: { brand: string }) {
  return (
    <footer className="mt-auto border-t bg-background">
      <div className="mx-auto flex max-w-7xl flex-col gap-2 px-4 py-6 text-sm text-muted-foreground sm:flex-row sm:justify-between md:px-6">
        <p>© {new Date().getFullYear()} {brand}</p>
        <nav className="flex gap-4">
          <Link href={publicRoutePath.products} className="hover:text-foreground">Shop</Link>
          <Link href={publicRoutePath.stores} className="hover:text-foreground">Stores</Link>
        </nav>
      </div>
    </footer>
  );
}
