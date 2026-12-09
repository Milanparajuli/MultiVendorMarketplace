/** A product as the shop window lists it (browse, store page, wishlist). */
export interface ProductCard {
  id: string;
  slug: string;
  title: string;
  minPrice: number;
  maxPrice: number;
  imageUrl: string | null;
  inStock: boolean;
  vendorId: string;
  vendorSlug: string;
  vendorName: string;
  categoryId: string;
  publishedAt: string;
  ratingCount: number;
  ratingAverage: number | null;
}
