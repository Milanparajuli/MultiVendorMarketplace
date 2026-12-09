import { type ApiDetail, RequestMethod } from "@/lib/api-request";

const base = "/inventory/vendors/{vendorId}/warehouses";

export const warehouseAPI = {
  getWarehouses: { controllerName: base, actionName: "SELLER_WAREHOUSES", requestMethod: RequestMethod.GET },
  create: { controllerName: base, actionName: "SELLER_WAREHOUSE_CREATE", requestMethod: RequestMethod.POST },
  update: { controllerName: `${base}/{warehouseId}`, actionName: "SELLER_WAREHOUSE_UPDATE", requestMethod: RequestMethod.PUT },
  makeMain: { controllerName: `${base}/{warehouseId}/main`, actionName: "SELLER_WAREHOUSE_MAIN", requestMethod: RequestMethod.POST },
  close: { controllerName: `${base}/{warehouseId}/active`, actionName: "SELLER_WAREHOUSE_CLOSE", requestMethod: RequestMethod.DELETE },
  open: { controllerName: `${base}/{warehouseId}/active`, actionName: "SELLER_WAREHOUSE_OPEN", requestMethod: RequestMethod.PUT },
} satisfies Record<string, ApiDetail>;

export interface Warehouse {
  id: string;
  name: string;
  code: string;
  province: string | null;
  district: string | null;
  city: string | null;
  area: string | null;
  phone: string | null;
  /** Restocks without a warehouse go here; dispatches take units from here first. */
  main: boolean;
  active: boolean;
  units: number;
  damaged: number;
  skus: number;
}
