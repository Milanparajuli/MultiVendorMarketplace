import { OrderDetailView } from "../_components/order-detail-view";

export const metadata = { title: "Order" };

export default async function Page({ params }: PageProps<"/admin/orders/[orderId]">) {
  const { orderId } = await params;
  return <OrderDetailView orderId={orderId} />;
}
