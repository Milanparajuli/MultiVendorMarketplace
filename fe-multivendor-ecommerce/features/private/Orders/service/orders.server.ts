import "server-only";

import { cache } from "react";
import { initApiRequest } from "@/lib/api-request";
import type { IOrder } from "../schema/orders.interface";
import { orderAPI } from "./orders.api";

export const getOrders = cache(async () => {
  const response = await initApiRequest<IOrder[]>({
    apiDetails: orderAPI.getOrders,
    requestData: { page: 1, size: 10, status: "" },
  });
  return response.data;
});
