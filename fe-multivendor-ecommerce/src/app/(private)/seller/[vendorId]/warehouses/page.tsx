import { WarehousesView } from "./_components/warehouses-view";

export const metadata = { title: "Warehouses" };

export default async function Page({ params }: PageProps<"/seller/[vendorId]/warehouses">) {
  const { vendorId } = await params;
  return <WarehousesView vendorId={vendorId} />;
}
