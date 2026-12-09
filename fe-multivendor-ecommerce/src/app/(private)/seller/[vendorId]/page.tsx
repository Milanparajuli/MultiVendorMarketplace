import { StoreOverviewView } from "./_components/store-overview-view";

export const metadata = { title: "Seller centre" };

export default async function Page({ params }: PageProps<"/seller/[vendorId]">) {
  const { vendorId } = await params;
  return <StoreOverviewView vendorId={vendorId} />;
}
