import { Store } from "lucide-react";
import Link from "next/link";
import { ThemeToggle } from "@/components/layout/theme-toggle";
import { Button } from "@/components/ui/button";
import { publicRoutePath } from "@/config/route-paths";

/** The marketplace's front page. Products, stores and the cart are added in the storefront step. */
export function StorefrontHomeView() {
  return (
    <main className="min-h-svh bg-muted/40">
      <header className="mx-auto flex max-w-6xl items-center justify-between p-4 md:p-6">
        <span className="flex items-center gap-2 font-semibold">
          <span className="flex size-8 items-center justify-center rounded-lg bg-primary text-primary-foreground"><Store className="size-4" /></span>
          Marketplace
        </span>
        <div className="flex items-center gap-2">
          <ThemeToggle />
          <Button variant="outline" asChild><Link href={publicRoutePath.login}>Sign in</Link></Button>
        </div>
      </header>
      <section className="mx-auto max-w-3xl px-6 py-24 text-center">
        <h1 className="text-4xl font-semibold tracking-tight">Welcome</h1>
        <p className="mt-3 text-muted-foreground">The shop opens here soon.</p>
      </section>
    </main>
  );
}
