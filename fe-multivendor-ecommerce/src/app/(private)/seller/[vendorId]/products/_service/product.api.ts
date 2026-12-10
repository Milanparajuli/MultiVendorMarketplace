import { type ApiDetail, RequestMethod } from "@/lib/api-request";

const base = "/catalog/vendors/{vendorId}/products";
const one = `${base}/{productId}`;

export const sellerProductAPI = {
  getProducts: { controllerName: base, actionName: "SELLER_PRODUCTS", requestMethod: RequestMethod.GET },
  getProduct: { controllerName: one, actionName: "SELLER_PRODUCT", requestMethod: RequestMethod.GET },
  create: { controllerName: base, actionName: "SELLER_PRODUCT_CREATE", requestMethod: RequestMethod.POST },
  update: { controllerName: one, actionName: "SELLER_PRODUCT_UPDATE", requestMethod: RequestMethod.PUT },
  remove: { controllerName: one, actionName: "SELLER_PRODUCT_DELETE", requestMethod: RequestMethod.DELETE },
  submit: { controllerName: `${one}/submit`, actionName: "SELLER_PRODUCT_SUBMIT", requestMethod: RequestMethod.POST },
  hide: { controllerName: `${one}/hide`, actionName: "SELLER_PRODUCT_HIDE", requestMethod: RequestMethod.POST },
  show: { controllerName: `${one}/show`, actionName: "SELLER_PRODUCT_SHOW", requestMethod: RequestMethod.POST },
  setPrice: { controllerName: `${one}/price`, actionName: "SELLER_PRODUCT_SET_PRICE", requestMethod: RequestMethod.PUT },
  addVariant: { controllerName: `${one}/variants`, actionName: "SELLER_VARIANT_ADD", requestMethod: RequestMethod.POST },
  updateVariant: { controllerName: `${one}/variants/{variantId}`, actionName: "SELLER_VARIANT_UPDATE", requestMethod: RequestMethod.PUT },
} satisfies Record<string, ApiDetail>;
