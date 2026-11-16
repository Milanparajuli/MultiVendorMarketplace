import type { IMoney } from "@/features/public/Catalog/schema/catalog.interface";

export type HomeProductKey = "chair" | "ceramics" | "tote" | "lamp";

export interface IHomeProduct {
  key: HomeProductKey;
  seller: string;
  price: IMoney;
  color: "terracotta" | "cream" | "olive" | "lilac";
}

export type HomeCategoryKey = "home" | "style" | "art" | "wellness";
