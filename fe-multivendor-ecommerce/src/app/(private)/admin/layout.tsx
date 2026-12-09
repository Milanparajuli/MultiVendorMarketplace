import { notFound } from "next/navigation";
import { DashboardShell } from "@/components/layout/dashboard-shell";
import { NoAccess } from "@/components/shared/no-access";
import { privateRoutePath } from "@/config/route-paths";
import { getServerSession } from "@/lib/auth/session.server";
import { STAFF_ROLES } from "@/lib/auth/session-user";
import { getCurrentTenant } from "@/lib/site/current-tenant.server";
import { NotificationBell } from "../_components/notification-bell";
import { adminNav } from "./_constants/admin-nav";

/** A marketplace's back office, for its ADMIN, MODERATOR and FINANCE staff (the API checks each call too). */
export default async function AdminLayout({ children }: { children: React.ReactNode }) {
  const tenant = await getCurrentTenant();
  if (!tenant) notFound();
  const session = await getServerSession();
  const roles = session?.roles ?? [];
  if (session && !roles.some((r) => STAFF_ROLES.includes(r))) return <NoAccess area="marketplace back office" />;
  return (
    <DashboardShell
      brand={{ name: tenant.name, subtitle: "Back office" }}
      groups={adminNav(roles, tenant.features)}
      homeHref={privateRoutePath.admin.overview}
      securityHref={privateRoutePath.account.security}
      headerItems={<div className="ml-auto"><NotificationBell /></div>}
    >
      {children}
    </DashboardShell>
  );
}
