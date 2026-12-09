import type { ShippingAddress } from "@/lib/orders/order.types";

export function ShippingAddressBlock({ address }: { address: ShippingAddress }) {
  return (
    <address className="space-y-0.5 text-sm not-italic">
      <p className="font-medium">{address.recipientName}</p>
      <p>{address.phone}</p>
      <p className="text-muted-foreground">{[address.area, address.city, address.district, address.province].filter(Boolean).join(", ")}</p>
      {address.landmark && <p className="text-muted-foreground">Near {address.landmark}</p>}
    </address>
  );
}
