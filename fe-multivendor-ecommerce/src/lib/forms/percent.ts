import { z } from "zod";

/** Commission is stored in basis points (100 = 1%) and typed as a percentage with up to 2 decimals. */
export const bpsToPercent = (bps: number) => String(Number((bps / 100).toFixed(2)));
export const percentToBps = (percent: string) => Math.round(Number(percent) * 100);

export const percentField = z.string().trim().regex(/^\d{1,3}(\.\d{1,2})?$/, "Enter a percentage, e.g. 10 or 12.5");

/** Message if a typed percentage is outside [minBps, maxBps], else null. */
export function outsideRange(percent: string, range: { minBps: number; maxBps: number } | undefined): string | null {
  if (!range) return null;
  const bps = percentToBps(percent);
  return bps < range.minBps || bps > range.maxBps ? `Must be between ${bpsToPercent(range.minBps)}% and ${bpsToPercent(range.maxBps)}%` : null;
}
