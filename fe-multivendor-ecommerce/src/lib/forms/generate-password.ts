const ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
/** Bytes at or above this would make the first letters likelier than the rest; they are dropped. */
const UNBIASED_LIMIT = Math.floor(256 / ALPHABET.length) * ALPHABET.length;

/** From the browser's CSPRNG, always with a letter and a digit (the backend's rule). */
export function generatePassword(length = 16): string {
  for (;;) {
    const chars = Array.from(crypto.getRandomValues(new Uint8Array(length * 2)))
      .filter((b) => b < UNBIASED_LIMIT)
      .map((b) => ALPHABET[b % ALPHABET.length]);
    const candidate = chars.join("").slice(0, length);
    if (candidate.length === length && /[A-Za-z]/.test(candidate) && /[0-9]/.test(candidate)) return candidate;
  }
}
