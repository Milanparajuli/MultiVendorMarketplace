import { SaleDetailView } from "../_components/sale-detail-view";

export const metadata = { title: "Order" };

export default async function Page({ params }: PageProps<"/seller/[vendorId]/orders/[vendorOrderId]">) {
  const { vendorId, vendorOrderId } = await params;
  return <SaleDetailView vendorId={vendorId} vendorOrderId={vendorOrderId} />;
}
