"use client";

import { Input } from "@/components/ui/input";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { DURATION_UNITS, type DurationUnit, type SettingDraft, type SettingMeta, settingUnitHint } from "../_schema/setting-value";

interface SettingValueInputProps {
  id?: string;
  meta: SettingMeta;
  draft: SettingDraft;
  onChange: (draft: SettingDraft) => void;
  invalid?: boolean;
}

/** One business rule's value, typed the way a person thinks of it (see setting-value.ts). */
export function SettingValueInput({ id, meta, draft, onChange, invalid }: SettingValueInputProps) {
  const hint = settingUnitHint(meta);
  return (
    <div className="flex gap-2">
      <div className="relative flex-1">
        {hint === "Rs" && <span className="pointer-events-none absolute top-1/2 left-2.5 -translate-y-1/2 text-sm text-muted-foreground">Rs</span>}
        <Input
          id={id}
          inputMode={meta.type === "ZONE" ? "text" : "decimal"}
          value={draft.amount}
          onChange={(e) => onChange({ ...draft, amount: e.target.value })}
          aria-invalid={invalid}
          className={hint === "Rs" ? "pl-8" : hint === "%" ? "pr-7" : undefined}
          placeholder={meta.type === "ZONE" ? "Asia/Kathmandu" : undefined}
        />
        {hint === "%" && <span className="pointer-events-none absolute top-1/2 right-2.5 -translate-y-1/2 text-sm text-muted-foreground">%</span>}
      </div>
      {meta.type === "DURATION" && (
        <Select value={draft.unit} onValueChange={(unit) => onChange({ ...draft, unit: unit as DurationUnit })}>
          <SelectTrigger className="w-28" aria-label="Unit">
            <SelectValue />
          </SelectTrigger>
          <SelectContent>
            {DURATION_UNITS.map((u) => <SelectItem key={u.value} value={u.value}>{u.label}</SelectItem>)}
          </SelectContent>
        </Select>
      )}
    </div>
  );
}
