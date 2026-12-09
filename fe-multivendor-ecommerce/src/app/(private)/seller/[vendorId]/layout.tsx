import { redirect } from "next/navigation";
import { DashboardShell } from "@/components/layout/dashboard-shell";
import { Button } from "@/components/ui/button";
import { privateRoutePath, publicRoutePath } from "@/config/route-paths";
import { getAsUser } from "@/lib/gateway/user-gateway.server";
import { NotificationBell } from "../../_components/notification-bell";
import { sellerNav } from "../_constants/seller-nav";
import type { Membership } from "../_schema/seller.schema";
import Link from "next/link";

/** One store's seller centre, for its owner and staff; pages show what their permissions allow. */
export default async function StoreLayout({ children, params }: LayoutProps<"/seller/[vendorId]">) {
  const { vendorId } = await params;
  const memberships = await getAsUser<Membership[]>("/api/v1/vendors/mine");
  const membership = memberships?.find((m) => m.vendorId === vendorId);
  if (!membership) redirect(privateRoutePath.seller.home);
  return (
    <DashboardShell
      brand={{ name: membership.displayName ?? membership.businessName, subtitle: "Seller centre" }}
      groups={sellerNav(membership)}
      homeHref={privateRoutePath.seller.overview(vendorId)}
      securityHref={privateRoutePath.account.security}
      headerItems={
        <div className="ml-auto flex items-center gap-1">
          {memberships && memberships.length > 1 && <Button variant="ghost" size="sm" asChild><Link href={privateRoutePath.seller.home}>Switch store</Link></Button>}
          {membership.status === "ACTIVE" && <Button variant="ghost" size="sm" asChild><Link href={publicRoutePath.store(membership.slug)}>View store</Link></Button>}
          <NotificationBell />
        </div>
      }
    >
      {children}
    </DashboardShell>
  );
}
