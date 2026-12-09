import { notFound } from "next/navigation";
import { getCurrentTenant } from "@/lib/site/current-tenant.server";

/** The seller centre belongs to a marketplace. */
export default async function SellerRootLayout({ children }: { children: React.ReactNode }) {
  if (!(await getCurrentTenant())) notFound();
  return children;
}
