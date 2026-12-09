import type { Metadata } from "next";
import { getPublic } from "@/lib/gateway/public-gateway.server";
import { ProductDetailView } from "../../_components/product-detail-view";
import type { PublicProduct } from "../../_schema/shop.schema";

const SLUG = /^[a-z0-9-]{1,180}$/;

export async function generateMetadata({ params }: PageProps<"/products/[slug]">): Promise<Metadata> {
  const { slug } = await params;
  const product = SLUG.test(slug) ? await getPublic<PublicProduct>(`/api/v1/products/${slug}`) : null;
  if (!product) return { title: "Product" };
  return {
    title: product.title,
    description: product.description.slice(0, 160),
    openGraph: { title: product.title, images: product.images.slice(0, 1) },
  };
}

export default async function Page({ params }: PageProps<"/products/[slug]">) {
  const { slug } = await params;
  return <ProductDetailView slug={slug} />;
}
