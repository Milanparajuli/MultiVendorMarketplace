"use client";

import { Minus, Plus } from "lucide-react";
import { Button } from "@/components/ui/button";

export function QuantityStepper({ value, onChange, max, disabled, label = "Quantity" }: { value: number; onChange: (v: number) => void; max: number; disabled?: boolean; label?: string }) {
  return (
    <div className="inline-flex items-center rounded-lg border bg-background" role="group" aria-label={label}>
      <Button type="button" variant="ghost" size="icon-sm" aria-label="One less" disabled={disabled || value <= 1} onClick={() => onChange(value - 1)}><Minus /></Button>
      <span className="w-9 text-center text-sm tabular-nums" aria-live="polite">{value}</span>
      <Button type="button" variant="ghost" size="icon-sm" aria-label="One more" disabled={disabled || value >= max} onClick={() => onChange(value + 1)}><Plus /></Button>
    </div>
  );
}
