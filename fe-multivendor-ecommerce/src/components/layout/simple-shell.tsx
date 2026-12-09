import { Store } from "lucide-react";
import Link from "next/link";
import { ThemeToggle } from "./theme-toggle";
import { UserMenu } from "./user-menu";

/** A single column under a slim header, for pages outside a dashboard (choosing a store, applying). */
export function SimpleShell({ brand, homeHref, securityHref, children }: { brand: string; homeHref: string; securityHref?: string; children: React.ReactNode }) {
  return (
    <div className="min-h-svh bg-muted/40">
      <header className="border-b bg-background">
        <div className="mx-auto flex h-14 max-w-5xl items-center justify-between px-4 md:px-6">
          <Link href={homeHref} className="flex items-center gap-2 font-semibold">
            <span className="flex size-8 items-center justify-center rounded-lg bg-primary text-primary-foreground"><Store className="size-4" /></span>
            {brand}
          </Link>
          <div className="flex items-center gap-1">
            <ThemeToggle />
            <UserMenu securityHref={securityHref} />
          </div>
        </div>
      </header>
      <main className="mx-auto flex max-w-3xl flex-col gap-6 px-4 py-8 md:px-6">{children}</main>
    </div>
  );
}
