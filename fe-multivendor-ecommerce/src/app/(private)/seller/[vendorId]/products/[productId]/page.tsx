import { ProductDetailView } from "../_components/product-detail-view";

export const metadata = { title: "Product" };

export default async function Page({ params }: PageProps<"/seller/[vendorId]/products/[productId]">) {
  const { vendorId, productId } = await params;
  return <ProductDetailView vendorId={vendorId} productId={productId} />;
}
