import { useCallback, useState } from "react";

/**
 * A key for one submission of a money form (the API's Idempotency-Key): resending it, e.g. after a lost answer,
 * cannot record the payment twice. Call `renew` after a success so the next submission is a new one.
 */
export function useIdempotencyKey(): [string, () => void] {
  const [key, setKey] = useState(() => crypto.randomUUID());
  const renew = useCallback(() => setKey(crypto.randomUUID()), []);
  return [key, renew];
}
