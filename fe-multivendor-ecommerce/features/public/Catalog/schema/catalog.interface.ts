export interface IMoney {
  amount: number;
  currency: string;
}

export interface IProduct {
  id?: number;
  slug?: string;
  name?: string;
  description?: string;
  price?: IMoney;
  imageUrl?: string;
}
