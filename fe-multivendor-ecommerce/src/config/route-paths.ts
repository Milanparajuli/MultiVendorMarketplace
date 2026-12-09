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
  },
  account: {
    overview: "/account",
    orders: "/account/orders",
    order: (id: string) => `/account/orders/${id}`,
    security: "/account/security",
  },
} as const;

/** Pages only for signed-out visitors: a signed-in user is sent on to their home. */
export const AUTH_ROUTES: readonly string[] = [publicRoutePath.login, publicRoutePath.register, publicRoutePath.forgotPassword];

/** Path prefixes that need a session. */
export const PRIVATE_PREFIXES: readonly string[] = ["/platform", "/admin", "/seller", "/account"];
