import { SimpleShell } from "@/components/layout/simple-shell";
import { privateRoutePath, publicRoutePath } from "@/config/route-paths";
import { getCurrentTenant } from "@/lib/site/current-tenant.server";
import { ApplyView } from "../_components/apply-view";

export const metadata = { title: "Open a store" };

export default async function Page() {
  const tenant = await getCurrentTenant();
  return (
    <SimpleShell brand={tenant?.name ?? "Marketplace"} homeHref={publicRoutePath.home} securityHref={privateRoutePath.account.security}>
      <ApplyView marketplace={tenant?.name ?? "the marketplace"} />
    </SimpleShell>
  );
}
