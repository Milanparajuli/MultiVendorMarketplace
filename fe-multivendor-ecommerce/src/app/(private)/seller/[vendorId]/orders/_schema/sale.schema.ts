import type { OrderItem, VendorOrderStatus } from "@/lib/orders/order.types";

export interface SaleRow {
  id: string;
  orderNumber: string;
  customerOrderNumber: string;
  status: VendorOrderStatus;
  paymentMethod: string;
  readyToShip: boolean;
  netAmount: number;
  itemCount: number;
  placedAt: string;
  acceptanceDueAt: string | null;
}

export interface Sale {
  id: string;
  orderNumber: string;
  customerOrderNumber: string;
  status: VendorOrderStatus;
  paymentMethod: string;
  /** Accepted and, if prepaid, fully paid: it may be handed to the courier. */
  readyToShip: boolean;
  goodsSubtotal: number;
  discountTotal: number;
  netAmount: number;
  placedAt: string;
  acceptanceDueAt: string | null;
  acceptedAt: string | null;
  dispatchedAt: string | null;
  deliveredAt: string | null;
  cancelledBy: string | null;
  cancelReason: string | null;
  items: OrderItem[];
}
