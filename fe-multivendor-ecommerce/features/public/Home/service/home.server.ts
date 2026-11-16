import "server-only";

import type { IHomeProduct } from "../schema/home.interface";

export const getFeaturedProducts = (): IHomeProduct[] => [
  { key: "chair", seller: "Atelier North", price: { amount: 289, currency: "USD" }, color: "terracotta" },
  { key: "ceramics", seller: "Mori Studio", price: { amount: 64, currency: "USD" }, color: "cream" },
  { key: "tote", seller: "Common Thread", price: { amount: 42, currency: "USD" }, color: "olive" },
  { key: "lamp", seller: "Lumen Works", price: { amount: 118, currency: "USD" }, color: "lilac" },
];
