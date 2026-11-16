import type { IMoney } from "@/features/public/Catalog/schema/catalog.interface";

export type OrderStatus = "PENDING" | "PAID" | "SHIPPED" | "DELIVERED" | "CANCELLED" | "REFUNDED";

export interface IOrder {
  id?: number;
  orderNumber?: string;
  status?: OrderStatus;
  total?: IMoney;
  createdAt?: string;
}

export interface IOrderParams {
  page?: number;
  size?: number;
  status?: OrderStatus | "";
}
