import { ProductReviewView } from "../_components/product-review-view";

export const metadata = { title: "Review product" };

export default async function Page({ params }: PageProps<"/admin/products/[productId]">) {
  const { productId } = await params;
  return <ProductReviewView productId={productId} />;
}
