export const privateRoutePath = {
  checkout: "/checkout",
  account: "/account",
  addresses: "/account/addresses",
  orders: "/account/orders",
  wishlist: "/account/wishlist",
} as const;

export const PRIVATE_PATH_PREFIXES = ["/checkout", "/account"] as const;
