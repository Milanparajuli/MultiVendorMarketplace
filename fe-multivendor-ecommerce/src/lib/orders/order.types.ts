/** An order as the customer and the marketplace staff see it (order-service CustomerOrderView). */

export type VendorOrderStatus = "AWAITING_ACCEPTANCE" | "ACCEPTED" | "DISPATCHED" | "DELIVERY_FAILED" | "DELIVERED" | "REJECTED" | "CANCELLED";

export interface OrderItem {
  variantId: string;
  productId: string;
  sku: string;
  productTitle: string;
  variantName: string;
  imageUrl: string | null;
  unitPrice: number;
  quantity: number;
  lineTotal: number;
  discountShare: number;
  netAmount: number;
  commissionRateBps: number;
  returnWindowDays: number;
  returnWindowEndsAt: string | null;
}

export interface VendorOrder {
  id: string;
  orderNumber: string;
  vendorId: string;
  vendorName: string;
  status: VendorOrderStatus;
  goodsSubtotal: number;
  discountTotal: number;
  netAmount: number;
  acceptanceDueAt: string | null;
  acceptedAt: string | null;
  dispatchedAt: string | null;
  deliveredAt: string | null;
  deliveryAttempts: number;
  cancelledBy: string | null;
  cancelReason: string | null;
  cancelledAt: string | null;
  items: OrderItem[];
}

export interface ShippingAddress {
  recipientName: string;
  phone: string;
  province: string;
  district: string;
  city: string;
  area: string;
  landmark: string | null;
}

export interface OrderView {
  id: string;
  orderNumber: string;
  customerId: string;
  status: string;
  paymentMethod: string;
  paymentStatus: string;
  goodsSubtotal: number;
  discountTotal: number;
  deliveryCharge: number;
  totalPayable: number;
  verifiedPaid: number;
  refunded: number;
  balanceDue: number;
  refundDue: number;
  couponCode: string | null;
  shippingAddress: ShippingAddress;
  placedAt: string;
  paymentDueAt: string | null;
  paidAt: string | null;
  cancelledAt: string | null;
  cancelReason: string | null;
  vendorOrders: VendorOrder[];
  history: { vendorOrderNumber: string | null; fromStatus: string | null; toStatus: string; actor: string | null; reason: string | null; at: string }[];
}

/** Parts a store has not shipped yet can still be cancelled. */
export const CANCELLABLE: readonly VendorOrderStatus[] = ["AWAITING_ACCEPTANCE", "ACCEPTED"];
