import { redirect } from "next/navigation";
import { SimpleShell } from "@/components/layout/simple-shell";
import { privateRoutePath, publicRoutePath } from "@/config/route-paths";
import { getAsUser } from "@/lib/gateway/user-gateway.server";
import { getCurrentTenant } from "@/lib/site/current-tenant.server";
import { StorePickerView } from "./_components/store-picker-view";
import type { Membership } from "./_schema/seller.schema";

export const metadata = { title: "Seller centre" };

/** No store yet: apply. One: open it. Several: choose. */
export default async function Page() {
  const [tenant, memberships] = await Promise.all([getCurrentTenant(), getAsUser<Membership[]>("/api/v1/vendors/mine")]);
  if (memberships?.length === 0) redirect(privateRoutePath.seller.apply);
  if (memberships?.length === 1) redirect(privateRoutePath.seller.overview(memberships[0].vendorId));
  return (
    <SimpleShell brand={tenant?.name ?? "Seller centre"} homeHref={publicRoutePath.home} securityHref={privateRoutePath.account.security}>
      <StorePickerView />
    </SimpleShell>
  );
}
