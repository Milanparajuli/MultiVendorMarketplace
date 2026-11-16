import "server-only";

import { cache } from "react";
import { initApiRequest } from "@/lib/api-request";
import type { IProduct } from "../schema/catalog.interface";
import { catalogAPI } from "./catalog.api";

export const getProducts = cache(async () => {
  const response = await initApiRequest<IProduct[]>({ apiDetails: catalogAPI.getProducts });
  return response.data;
});

export const getProductBySlug = cache(async (slug: string) => {
  const response = await initApiRequest<IProduct>({
    apiDetails: catalogAPI.getProductBySlug,
    pathVariables: { slug },
  });
  return response.data;
});
