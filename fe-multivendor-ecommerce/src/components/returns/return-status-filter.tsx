"use client";

import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { RETURN_STATUS } from "@/lib/returns/returns";

/** "all" or a return status. */
export function ReturnStatusFilter({ value, onChange }: { value: string; onChange: (v: string) => void }) {
  return (
    <Select value={value} onValueChange={onChange}>
      <SelectTrigger className="w-52" aria-label="Status"><SelectValue /></SelectTrigger>
      <SelectContent>
        <SelectItem value="all">All returns</SelectItem>
        {Object.entries(RETURN_STATUS).map(([v, s]) => <SelectItem key={v} value={v}>{s.label}</SelectItem>)}
      </SelectContent>
    </Select>
  );
}
