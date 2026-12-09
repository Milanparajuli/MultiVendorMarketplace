import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export interface Review {
  id: string;
  productId: string;
  productSlug: string;
  productTitle: string;
  rating: number;
  title: string | null;
  body: string | null;
  reviewerName: string;
  /** Only in the store's and staff's lists. */
  status: "VISIBLE" | "HIDDEN" | null;
  hiddenReason: string | null;
  reply: string | null;
  repliedAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface ReviewSummary {
  average: number | null;
  count: number;
  /** Visible reviews per star rating, "5" down to "1". */
  counts: Record<string, number>;
}

export interface ProductReviews {
  summary: ReviewSummary;
  reviews: CursorPage<Review>;
}

export interface MyReview {
  canReview: boolean;
  review: Review | null;
}

const product = "/products/{productId}/reviews";
const vendor = "/catalog/vendors/{vendorId}/reviews";
const admin = "/admin/catalog/reviews";

export const reviewAPI = {
  getForProduct: { controllerName: product, actionName: "PRODUCT_REVIEWS", requestMethod: RequestMethod.GET },
  getMine: { controllerName: `${product}/mine`, actionName: "MY_REVIEW", requestMethod: RequestMethod.GET },
  write: { controllerName: `${product}/mine`, actionName: "MY_REVIEW_WRITE", requestMethod: RequestMethod.PUT },
  deleteMine: { controllerName: `${product}/mine`, actionName: "MY_REVIEW_DELETE", requestMethod: RequestMethod.DELETE },
  getForVendor: { controllerName: vendor, actionName: "SELLER_REVIEWS", requestMethod: RequestMethod.GET },
  reply: { controllerName: `${vendor}/{reviewId}/reply`, actionName: "SELLER_REVIEW_REPLY", requestMethod: RequestMethod.PUT },
  removeReply: { controllerName: `${vendor}/{reviewId}/reply`, actionName: "SELLER_REVIEW_REPLY_REMOVE", requestMethod: RequestMethod.DELETE },
  getAll: { controllerName: admin, actionName: "ADMIN_REVIEWS", requestMethod: RequestMethod.GET },
  hide: { controllerName: `${admin}/{reviewId}/hide`, actionName: "ADMIN_REVIEW_HIDE", requestMethod: RequestMethod.POST },
  show: { controllerName: `${admin}/{reviewId}/show`, actionName: "ADMIN_REVIEW_SHOW", requestMethod: RequestMethod.POST },
} satisfies Record<string, ApiDetail>;
