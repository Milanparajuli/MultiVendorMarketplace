import { getCurrentTenant } from "@/lib/site/current-tenant.server";
import { StorefrontHomeView } from "./_components/storefront-home-view";

export default async function Page() {
  const tenant = await getCurrentTenant();
  return <StorefrontHomeView marketplace={tenant?.name ?? "Marketplace"} />;
}
