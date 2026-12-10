/** Every path in the app. Navigate only through these; never write a path literal in a component. */
export const publicRoutePath = {
  home: "/",
  welcome: "/welcome",
  login: "/login",
  register: "/register",
  forgotPassword: "/forgot-password",
  products: "/products",
  product: (slug: string) => `/products/${slug}`,
  stores: "/stores",
  store: (slug: string) => `/stores/${slug}`,
  cart: "/cart",
  checkout: "/checkout",
} as const;

export const privateRoutePath = {
  platform: {
    overview: "/platform",
    marketplaces: "/platform/marketplaces",
    newMarketplace: "/platform/marketplaces/new",
    marketplace: (id: string) => `/platform/marketplaces/${id}`,
    plans: "/platform/plans",
    newPlan: "/platform/plans/new",
    plan: (id: string) => `/platform/plans/${id}`,
    jobs: "/platform/jobs",
  },
  admin: {
    overview: "/admin",
    staff: "/admin/staff",
    activity: "/admin/activity",
    stores: "/admin/stores",
    store: (id: string) => `/admin/stores/${id}`,
    categories: "/admin/categories",
    commission: "/admin/commission",
    products: "/admin/products",
    product: (id: string) => `/admin/products/${id}`,
    prohibitedTerms: "/admin/prohibited-terms",
    reviews: "/admin/reviews",
    returns: "/admin/returns",
    orders: "/admin/orders",
    order: (id: string) => `/admin/orders/${id}`,
    coupons: "/admin/coupons",
    payments: "/admin/payments",
    payment: (id: string) => `/admin/payments/${id}`,
    manualPayments: "/admin/payments/manual",
    paymentSettings: "/admin/payments/settings",
  },
  seller: {
    home: "/seller",
    apply: "/seller/apply",
    overview: (v: string) => `/seller/${v}`,
    orders: (v: string) => `/seller/${v}/orders`,
    order: (v: string, id: string) => `/seller/${v}/orders/${id}`,
    products: (v: string) => `/seller/${v}/products`,
    newProduct: (v: string) => `/seller/${v}/products/new`,
    product: (v: string, id: string) => `/seller/${v}/products/${id}`,
    inventory: (v: string) => `/seller/${v}/inventory`,
    warehouses: (v: string) => `/seller/${v}/warehouses`,
    commission: (v: string) => `/seller/${v}/commission`,
    profile: (v: string) => `/seller/${v}/profile`,
    payouts: (v: string) => `/seller/${v}/payouts`,
    team: (v: string) => `/seller/${v}/team`,
    reviews: (v: string) => `/seller/${v}/reviews`,
    returns: (v: string) => `/seller/${v}/returns`,
  },
  account: {
    overview: "/account",
    orders: "/account/orders",
    order: (id: string) => `/account/orders/${id}`,
    addresses: "/account/addresses",
    paymentReturn: (provider: "esewa" | "khalti") => `/account/payments/${provider}`,
    notifications: "/account/notifications",
    wishlist: "/account/wishlist",
    returns: "/account/returns",
    security: "/account/security",
  },
} as const;

/** Pages only for signed-out visitors: a signed-in user is sent on to their home. */
export const AUTH_ROUTES: readonly string[] = [publicRoutePath.login, publicRoutePath.register, publicRoutePath.forgotPassword];

/** Path prefixes that need a session. */
export const PRIVATE_PREFIXES: readonly string[] = ["/platform", "/admin", "/seller", "/account", "/checkout"];
