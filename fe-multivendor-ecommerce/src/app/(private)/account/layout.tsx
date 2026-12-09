import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { StoreFooter, StoreHeader } from "@/components/storefront/store-header";
import { getCurrentTenant } from "@/lib/site/current-tenant.server";
import { AccountNav } from "./_components/account-nav";

export async function generateMetadata(): Promise<Metadata> {
  const tenant = await getCurrentTenant();
  return tenant ? { title: { default: "Your account", template: `%s · ${tenant.name}` } } : {};
}

/** A shopper's own pages, under the shop's header so they can keep shopping. */
export default async function AccountLayout({ children }: { children: React.ReactNode }) {
  const tenant = await getCurrentTenant();
  if (!tenant) notFound();
  return (
    <div className="flex min-h-svh flex-col bg-muted/30">
      <StoreHeader brand={tenant.name} />
      <div className="mx-auto grid w-full max-w-7xl flex-1 gap-6 px-4 py-6 md:grid-cols-[200px_minmax(0,1fr)] md:px-6 md:py-8">
        <AccountNav />
        <main className="flex min-w-0 flex-col gap-6">{children}</main>
      </div>
      <StoreFooter brand={tenant.name} />
    </div>
  );
}
