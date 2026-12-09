import { StoreDetailView } from "../_components/store-detail-view";

export const metadata = { title: "Store" };

export default async function Page({ params }: PageProps<"/admin/stores/[vendorId]">) {
  const { vendorId } = await params;
  return <StoreDetailView vendorId={vendorId} />;
}
