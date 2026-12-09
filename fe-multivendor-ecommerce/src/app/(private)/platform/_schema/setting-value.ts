import { formatBps, formatCurrency, formatDuration } from "@/lib/utils";
import type { Catalogue, Setting, SettingType } from "./platform.schema";

export type SettingMeta = Catalogue["settings"][number];
export type DurationUnit = "M" | "H" | "D";

export const DURATION_UNITS: { value: DurationUnit; label: string; minutes: number }[] = [
  { value: "M", label: "minutes", minutes: 1 },
  { value: "H", label: "hours", minutes: 60 },
  { value: "D", label: "days", minutes: 1440 },
];

/** What a person types: an amount, plus a unit for durations. Commission is typed as a percentage. */
export interface SettingDraft {
  amount: string;
  unit: DurationUnit;
}

const isBps = (setting: Setting) => setting.endsWith("_BPS");

function durationMinutes(iso: string): number | null {
  const m = /^P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?$/.exec(iso);
  return m ? Number(m[1] ?? 0) * 1440 + Number(m[2] ?? 0) * 60 + Number(m[3] ?? 0) + Math.floor(Number(m[4] ?? 0) / 60) : null;
}

/** A comparable number for a value in the API's form (minutes, rupees, basis points); null if malformed. */
function magnitude(type: SettingType, wire: string): number | null {
  if (type === "DURATION") return durationMinutes(wire);
  if (type === "ZONE") return null;
  const n = Number(wire);
  return Number.isFinite(n) ? n : null;
}

export function formatSettingValue(meta: Pick<SettingMeta, "type" | "setting">, wire: string | null | undefined): string {
  if (wire === null || wire === undefined) return "—";
  switch (meta.type) {
    case "DURATION": return formatDuration(wire);
    case "MONEY": return formatCurrency(Number(wire));
    case "INTEGER": return isBps(meta.setting) ? formatBps(Number(wire)) : wire;
    case "ZONE": return wire;
  }
}

export function toDraft(meta: SettingMeta, wire: string | null | undefined): SettingDraft {
  const value = wire ?? meta.defaultValue;
  if (meta.type === "DURATION") {
    const minutes = durationMinutes(value) ?? 0;
    const unit = [...DURATION_UNITS].reverse().find((u) => minutes > 0 && minutes % u.minutes === 0) ?? DURATION_UNITS[1];
    return { amount: String(minutes / unit.minutes), unit: unit.value };
  }
  if (meta.type === "INTEGER" && isBps(meta.setting)) return { amount: String(Number(value) / 100), unit: "H" };
  return { amount: value, unit: "H" };
}

/** The draft in the API's form, or a message saying what is wrong with it. */
export function fromDraft(meta: SettingMeta, draft: SettingDraft): { ok: true; value: string } | { ok: false; message: string } {
  const amount = draft.amount.trim();
  if (!amount) return { ok: false, message: "Enter a value" };
  let wire: string;
  if (meta.type === "ZONE") {
    if (!/^[A-Za-z_]+(\/[A-Za-z0-9_+-]+)*$/.test(amount)) return { ok: false, message: "Enter a time zone such as Asia/Kathmandu" };
    return { ok: true, value: amount };
  } else if (meta.type === "DURATION") {
    if (!/^\d+$/.test(amount)) return { ok: false, message: "Enter a whole number" };
    wire = draft.unit === "D" ? `P${amount}D` : `PT${amount}${draft.unit}`;
  } else if (meta.type === "INTEGER" && isBps(meta.setting)) {
    if (!/^\d+(\.\d{1,2})?$/.test(amount)) return { ok: false, message: "Enter a percentage with up to 2 decimals" };
    wire = String(Math.round(Number(amount) * 100));
  } else {
    if (!/^\d+(\.\d{1,2})?$/.test(amount)) return { ok: false, message: "Enter a number" };
    wire = meta.type === "INTEGER" ? String(Math.round(Number(amount))) : amount;
  }
  const n = magnitude(meta.type, wire);
  const min = meta.min === null ? null : magnitude(meta.type, meta.min);
  const max = meta.max === null ? null : magnitude(meta.type, meta.max);
  if (n === null) return { ok: false, message: "Enter a valid value" };
  if ((min !== null && n < min) || (max !== null && n > max)) {
    return { ok: false, message: `Must be between ${formatSettingValue(meta, meta.min)} and ${formatSettingValue(meta, meta.max)}` };
  }
  return { ok: true, value: wire };
}

export function settingUnitHint(meta: SettingMeta): string | null {
  if (meta.type === "MONEY") return "Rs";
  if (meta.type === "INTEGER" && isBps(meta.setting)) return "%";
  return null;
}
