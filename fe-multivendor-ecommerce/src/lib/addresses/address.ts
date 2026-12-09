import { z } from "zod";
import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export interface Address {
  id: string;
  label: string | null;
  recipientName: string;
  phone: string;
  province: string;
  district: string;
  city: string;
  area: string;
  landmark: string | null;
  isDefault: boolean;
}

export const PROVINCES = ["Koshi", "Madhesh", "Bagmati", "Gandaki", "Lumbini", "Karnali", "Sudurpashchim"];

const text = (max: number, required = true) => {
  const base = z.string().trim().max(max, `At most ${max} characters`).regex(/^[^<>\p{Cc}]*$/u, "Remove < and > characters");
  return required ? base.min(1, "Required") : base;
};

export const addressSchema = z.object({
  label: text(40, false),
  recipientName: text(120),
  phone: z.string().trim().regex(/^\+?[0-9]{7,15}$/, "Enter a phone number, e.g. 9812345678"),
  province: text(40),
  district: text(60),
  city: text(80),
  area: text(200),
  landmark: text(200, false),
  makeDefault: z.boolean(),
});
export type AddressForm = z.infer<typeof addressSchema>;
export const ADDRESS_FIELDS = ["label", "recipientName", "phone", "province", "district", "city", "area", "landmark"];

export const toAddressBody = (v: AddressForm) => ({ ...v, label: v.label || null, landmark: v.landmark || null });

export const addressDefaults = (a?: Address, name = ""): AddressForm => ({
  label: a?.label ?? "",
  recipientName: a?.recipientName ?? name,
  phone: a?.phone ?? "",
  province: a?.province ?? "",
  district: a?.district ?? "",
  city: a?.city ?? "",
  area: a?.area ?? "",
  landmark: a?.landmark ?? "",
  makeDefault: a?.isDefault ?? false,
});

export const formatAddress = (a: Pick<Address, "area" | "city" | "district" | "province">) => [a.area, a.city, a.district, a.province].filter(Boolean).join(", ");

export const addressAPI = {
  getAddresses: { controllerName: "/addresses", actionName: "ADDRESSES", requestMethod: RequestMethod.GET },
  create: { controllerName: "/addresses", actionName: "ADDRESS_CREATE", requestMethod: RequestMethod.POST },
  update: { controllerName: "/addresses/{id}", actionName: "ADDRESS_UPDATE", requestMethod: RequestMethod.PUT },
  remove: { controllerName: "/addresses/{id}", actionName: "ADDRESS_DELETE", requestMethod: RequestMethod.DELETE },
} satisfies Record<string, ApiDetail>;
