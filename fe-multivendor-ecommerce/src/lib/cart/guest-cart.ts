/**
 * A signed-out shopper's cart, kept in this browser (one per marketplace, since each has its own host). It holds
 * only what was picked; prices and stock always come from the API. Moved into the account cart on sign-in.
 */
export interface GuestItem {
  variantId: string;
  quantity: number;
  priceAtAdd?: number;
}

const KEY = "mvm-guest-cart";
const MAX_LINES = 50;
const MAX_QUANTITY = 100;
const EMPTY: GuestItem[] = [];
const listeners = new Set<() => void>();
let cache: { raw: string | null; items: GuestItem[] } | null = null;

function parse(raw: string | null): GuestItem[] {
  if (!raw) return EMPTY;
  try {
    const value: unknown = JSON.parse(raw);
    if (!Array.isArray(value)) return EMPTY;
    return value
      .filter((i): i is GuestItem => typeof i?.variantId === "string" && /^[0-9a-f-]{36}$/i.test(i.variantId) && Number.isInteger(i.quantity) && i.quantity > 0)
      .slice(0, MAX_LINES)
      .map((i) => ({ variantId: i.variantId, quantity: Math.min(i.quantity, MAX_QUANTITY), priceAtAdd: typeof i.priceAtAdd === "number" ? i.priceAtAdd : undefined }));
  } catch {
    return EMPTY;
  }
}

export function readGuestCart(): GuestItem[] {
  if (typeof window === "undefined") return EMPTY;
  const raw = window.localStorage.getItem(KEY);
  if (cache?.raw !== raw) cache = { raw, items: parse(raw) };
  return cache.items;
}

function write(items: GuestItem[]) {
  if (items.length === 0) window.localStorage.removeItem(KEY);
  else window.localStorage.setItem(KEY, JSON.stringify(items));
  listeners.forEach((l) => l());
}

export function subscribeGuestCart(listener: () => void) {
  listeners.add(listener);
  const onStorage = (e: StorageEvent) => e.key === KEY && listener();
  window.addEventListener("storage", onStorage);
  return () => {
    listeners.delete(listener);
    window.removeEventListener("storage", onStorage);
  };
}

export const getServerGuestCart = () => EMPTY;

export class GuestCartFullError extends Error {}

/** Adds to what is there (up to 100), like the account cart. */
export function addToGuestCart(variantId: string, quantity: number, priceAtAdd?: number) {
  const items = readGuestCart();
  const found = items.find((i) => i.variantId === variantId);
  if (!found && items.length >= MAX_LINES) throw new GuestCartFullError("Your cart holds at most 50 different items.");
  write(found
    ? items.map((i) => (i.variantId === variantId ? { ...i, quantity: Math.min(i.quantity + quantity, MAX_QUANTITY), priceAtAdd: priceAtAdd ?? i.priceAtAdd } : i))
    : [...items, { variantId, quantity: Math.min(quantity, MAX_QUANTITY), priceAtAdd }]);
}

export const setGuestQuantity = (variantId: string, quantity: number) =>
  write(readGuestCart().map((i) => (i.variantId === variantId ? { ...i, quantity: Math.min(Math.max(quantity, 1), MAX_QUANTITY) } : i)));

export const removeFromGuestCart = (variantId: string) => write(readGuestCart().filter((i) => i.variantId !== variantId));

export const clearGuestCart = () => write(EMPTY);
