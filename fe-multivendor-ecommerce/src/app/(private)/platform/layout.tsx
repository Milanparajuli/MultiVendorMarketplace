import { notFound } from "next/navigation";
import { DashboardShell } from "@/components/layout/dashboard-shell";
import { NoAccess } from "@/components/shared/no-access";
import { privateRoutePath } from "@/config/route-paths";
import { siteConfig } from "@/config/site";
import { getServerSession, getSite } from "@/lib/auth/session.server";
import { PLATFORM_NAV } from "./_constants/platform-nav";

/** The platform console: only on the platform host, only for SUPER_ADMIN (the API enforces the same). */
export default async function PlatformLayout({ children }: { children: React.ReactNode }) {
  if ((await getSite()).kind !== "platform") notFound();
  const session = await getServerSession();
  if (session && !session.roles.includes("SUPER_ADMIN")) return <NoAccess area="platform console" />;
  return (
    <DashboardShell brand={{ name: siteConfig.name, subtitle: siteConfig.platformName }} groups={PLATFORM_NAV} homeHref={privateRoutePath.platform.overview}>
      {children}
    </DashboardShell>
  );
}
