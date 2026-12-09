import { MarketplaceDetailView } from "../_components/marketplace-detail-view";

export const metadata = { title: "Marketplace" };

export default async function Page({ params }: PageProps<"/platform/marketplaces/[tenantId]">) {
  const { tenantId } = await params;
  return <MarketplaceDetailView tenantId={tenantId} />;
}
