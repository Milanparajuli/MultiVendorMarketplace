import { StoreProfileView } from "./_components/store-profile-view";

export const metadata = { title: "Store profile" };

export default async function Page({ params }: PageProps<"/seller/[vendorId]/profile">) {
  const { vendorId } = await params;
  return <StoreProfileView vendorId={vendorId} />;
}
