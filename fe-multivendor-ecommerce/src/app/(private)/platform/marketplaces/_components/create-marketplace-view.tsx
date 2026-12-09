import { PageHeader } from "@/components/layout/page-header";
import { CreateMarketplaceForm } from "./create-marketplace-form";

export function CreateMarketplaceView() {
  return (
    <>
      <PageHeader title="New marketplace" description="Its own stores, products, orders and staff, on its own address. Ready within seconds." />
      <CreateMarketplaceForm />
    </>
  );
}
