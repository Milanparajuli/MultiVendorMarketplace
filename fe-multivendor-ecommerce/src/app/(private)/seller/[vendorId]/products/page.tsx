import { ProductsView } from "./_components/products-view";

export const metadata = { title: "Products" };

export default async function Page({ params }: PageProps<"/seller/[vendorId]/products">) {
  const { vendorId } = await params;
  return <ProductsView vendorId={vendorId} />;
}
