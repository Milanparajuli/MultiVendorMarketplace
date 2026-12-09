export { cn } from "cn";

const money = new Intl.NumberFormat("en-IN", { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const number = new Intl.NumberFormat("en-IN");
const date = new Intl.DateTimeFormat("en-GB", { day: "numeric", month: "short", year: "numeric" });
const dateTime = new Intl.DateTimeFormat("en-GB", { day: "numeric", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit" });

type Amount = number | string | null | undefined;

/** Money from the API (a number or a decimal string) as "Rs 1,250.00"; "—" when missing. */
export function formatCurrency(value: Amount): string {
  if (value === null || value === undefined || value === "") return "—";
  const n = typeof value === "number" ? value : Number(value);
  return Number.isFinite(n) ? `Rs ${money.format(n)}` : "—";
}

export function formatNumber(value: number | null | undefined): string {
  return value === null || value === undefined ? "—" : number.format(value);
}

/** An ISO-8601 instant as "9 Dec 2026"; "—" when missing. */
export function formatDate(value: string | null | undefined): string {
  return value ? date.format(new Date(value)) : "—";
}

export function formatDateTime(value: string | null | undefined): string {
  return value ? dateTime.format(new Date(value)) : "—";
}

/** Basis points as a percentage: 1250 → "12.5%". */
export function formatBps(bps: number | null | undefined): string {
  return bps === null || bps === undefined ? "—" : `${Number((bps / 100).toFixed(2))}%`;
}

/** An ISO-8601 duration ("PT24H", "P3D", "PT90M") in words: "24 hours", "3 days", "1 hour 30 minutes". */
export function formatDuration(iso: string | null | undefined): string {
  const m = iso ? /^P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?$/.exec(iso) : null;
  if (!m) return iso ?? "—";
  const minutes = Number(m[1] ?? 0) * 1440 + Number(m[2] ?? 0) * 60 + Number(m[3] ?? 0);
  const days = Math.floor(minutes / 1440);
  const hours = Math.floor((minutes % 1440) / 60);
  const mins = minutes % 60;
  const parts = [[days, "day"], [hours, "hour"], [mins, "minute"]] as const;
  const words = parts.filter(([n]) => n > 0).map(([n, unit]) => `${n} ${unit}${n === 1 ? "" : "s"}`);
  return words.length > 0 ? words.join(" ") : `${Number(m[4] ?? 0)} seconds`;
}
