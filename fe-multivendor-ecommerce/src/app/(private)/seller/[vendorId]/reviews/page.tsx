import { SellerReviewsView } from "./_components/seller-reviews-view";

export const metadata = { title: "Reviews" };

export default async function Page({ params }: PageProps<"/seller/[vendorId]/reviews">) {
  const { vendorId } = await params;
  return <SellerReviewsView vendorId={vendorId} />;
}
