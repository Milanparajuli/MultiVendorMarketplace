import { PageHeader } from "@/components/layout/page-header";
import { OrderList } from "../_components/order-list";

export const metadata = { title: "Orders" };

export default function Page() {
  return (
    <>
      <PageHeader title="Orders" description="Everything you have ordered, newest first." />
      <OrderList />
    </>
  );
}
