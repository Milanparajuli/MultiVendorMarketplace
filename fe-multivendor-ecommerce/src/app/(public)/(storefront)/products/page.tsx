import { Suspense } from "react";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { ProductsView } from "../_components/products-view";

export const metadata = { title: "Shop" };

export default function Page() {
  return <Suspense fallback={<PageSkeleton />}><ProductsView /></Suspense>;
}
