import { Suspense } from "react";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { MyOrderView } from "../../_components/my-order-view";

export const metadata = { title: "Order" };

export default async function Page({ params }: PageProps<"/account/orders/[orderId]">) {
  const { orderId } = await params;
  return <Suspense fallback={<PageSkeleton />}><MyOrderView orderId={orderId} /></Suspense>;
}
