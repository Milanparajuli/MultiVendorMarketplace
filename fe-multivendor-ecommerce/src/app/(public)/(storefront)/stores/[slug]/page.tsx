import type { Metadata } from "next";
import { getPublic } from "@/lib/gateway/public-gateway.server";
import { StorePageView } from "../../_components/store-page-view";
import type { PublicStorePage } from "../../_schema/shop.schema";

const SLUG = /^[a-z0-9-]{1,80}$/;

export async function generateMetadata({ params }: PageProps<"/stores/[slug]">): Promise<Metadata> {
  const { slug } = await params;
  const store = SLUG.test(slug) ? await getPublic<PublicStorePage>(`/api/v1/stores/${slug}`) : null;
  return store ? { title: store.displayName, description: store.description?.slice(0, 160) } : { title: "Store" };
}

export default async function Page({ params }: PageProps<"/stores/[slug]">) {
  const { slug } = await params;
  return <StorePageView slug={slug} />;
}
