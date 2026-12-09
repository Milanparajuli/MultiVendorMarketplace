import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export type CartIssue = "UNAVAILABLE" | "INSUFFICIENT_STOCK" | "PRICE_CHANGED";

export interface CartLine {
  variantId: string;
  productId: string;
  sku: string;
  productTitle: string;
  variantName: string;
  imageUrl: string | null;
  unitPrice: number;
  priceAtAdd: number;
  quantity: number;
  available: number;
  lineTotal: number;
  discountShare: number;
  netAmount: number;
  issue: CartIssue | null;
}

/** GET /cart and POST /checkout/preview: the cart priced today, grouped by store. */
export interface CartQuote {
  stores: { vendorId: string; vendorName: string; lines: CartLine[] }[];
  goodsSubtotal: number;
  discount: number;
  couponCode: string | null;
  deliveryCharge: number;
  total: number;
  itemCount: number;
  /** Some line needs attention (gone, short of stock): checkout is refused until it is fixed. */
  blocked: boolean;
}

export const CART_ISSUE: Record<CartIssue, string> = {
  UNAVAILABLE: "No longer sold: remove it",
  INSUFFICIENT_STOCK: "Not enough in stock: lower the quantity",
  PRICE_CHANGED: "The price changed since you added it",
};

export const MAX_QUANTITY = 100;

export const cartAPI = {
  getCart: { controllerName: "/cart", actionName: "CART", requestMethod: RequestMethod.GET },
  clear: { controllerName: "/cart", actionName: "CART_CLEAR", requestMethod: RequestMethod.DELETE },
  add: { controllerName: "/cart/items", actionName: "CART_ADD", requestMethod: RequestMethod.POST },
  setQuantity: { controllerName: "/cart/items/{variantId}", actionName: "CART_SET", requestMethod: RequestMethod.PUT },
  remove: { controllerName: "/cart/items/{variantId}", actionName: "CART_REMOVE", requestMethod: RequestMethod.DELETE },
  preview: { controllerName: "/checkout/preview", actionName: "CHECKOUT_PREVIEW", requestMethod: RequestMethod.POST },
  guestQuote: { controllerName: "/cart/guest-quote", actionName: "CART_GUEST_QUOTE", requestMethod: RequestMethod.POST },
  merge: { controllerName: "/cart/merge", actionName: "CART_MERGE", requestMethod: RequestMethod.POST },
} satisfies Record<string, ApiDetail>;
