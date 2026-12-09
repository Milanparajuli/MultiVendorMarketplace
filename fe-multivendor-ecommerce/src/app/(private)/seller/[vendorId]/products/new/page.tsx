import { NewProductView } from "../_components/new-product-view";

export const metadata = { title: "New product" };

export default async function Page({ params }: PageProps<"/seller/[vendorId]/products/new">) {
  const { vendorId } = await params;
  return <NewProductView vendorId={vendorId} />;
}
