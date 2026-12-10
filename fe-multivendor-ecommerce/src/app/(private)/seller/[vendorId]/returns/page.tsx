import { SellerReturnsView } from "./_components/seller-returns-view";

export const metadata = { title: "Returns" };

export default async function Page({ params }: PageProps<"/seller/[vendorId]/returns">) {
  const { vendorId } = await params;
  return <SellerReturnsView vendorId={vendorId} />;
}
