export interface ICartItem {
  productKey: string;
  quantity: number;
}

export type IAddToCartPayload = ICartItem;

export interface ICart {
  items: ICartItem[];
  totalItems: number;
}
