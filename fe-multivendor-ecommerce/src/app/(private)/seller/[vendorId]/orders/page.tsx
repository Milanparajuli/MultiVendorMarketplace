import { SalesView } from "./_components/sales-view";

export const metadata = { title: "Orders" };

export default async function Page({ params }: PageProps<"/seller/[vendorId]/orders">) {
  const { vendorId } = await params;
  return <SalesView vendorId={vendorId} />;
}
