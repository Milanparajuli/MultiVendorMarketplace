import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { StoreFooter, StoreHeader } from "@/components/storefront/store-header";
import { getCurrentTenant } from "@/lib/site/current-tenant.server";

export async function generateMetadata(): Promise<Metadata> {
  const tenant = await getCurrentTenant();
  return tenant ? { title: { default: tenant.name, template: `%s · ${tenant.name}` } } : {};
}

/** The marketplace's shop: every page under one header and footer. */
export default async function StorefrontLayout({ children }: { children: React.ReactNode }) {
  const tenant = await getCurrentTenant();
  if (!tenant) notFound();
  return (
    <div className="flex min-h-svh flex-col bg-muted/30">
      <StoreHeader brand={tenant.name} />
      <main className="mx-auto flex w-full max-w-7xl flex-1 flex-col gap-6 px-4 py-6 md:gap-8 md:px-6 md:py-8">{children}</main>
      <StoreFooter brand={tenant.name} />
    </div>
  );
}
