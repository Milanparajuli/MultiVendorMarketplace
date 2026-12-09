"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { CalendarClock, Pause } from "lucide-react";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { type PauseInput, pauseSchema } from "../../jobs/_schema/job.schema";
import { marketplaceAPI } from "../_service/marketplace.api";
import { useMarketplaceJobAction } from "../_service/marketplace-job.query";

const reason = pauseSchema.shape.reason;
const scheduleSchema = z.object({
  when: z
    .string()
    .trim()
    .min(1, "Enter an interval like 15m or 2h, or a 6-field cron")
    .refine((v) => /^\d+\s*[smh]$/i.test(v) || (/^[0-9*?/,#LW A-Z-]+$/.test(v) && v.split(/\s+/).length === 6), "Use 30s, 15m, 2h, or a cron with 6 fields (0 30 3 * * *)"),
  reason,
});
type ScheduleInput = z.infer<typeof scheduleSchema>;

/** 15m → PT15M; anything else is sent as a cron. */
const toSchedule = (when: string) => {
  const m = /^(\d+)\s*([smh])$/i.exec(when);
  return m ? { every: `PT${m[1]}${m[2].toUpperCase()}`, cron: null } : { every: null, cron: when };
};

export function ScheduleJobDialog({ tenantId, jobKey, schedule }: { tenantId: string; jobKey: string; schedule: string }) {
  const [open, setOpen] = useState(false);
  const mutation = useMarketplaceJobAction(tenantId, marketplaceAPI.setSchedule);
  const form = useForm<ScheduleInput>({ resolver: zodResolver(scheduleSchema), defaultValues: { when: "", reason: "" } });
  const submit = form.handleSubmit((v) =>
    mutation.mutate(
      { jobKey, body: { ...toSchedule(v.when), reason: v.reason } },
      { onSuccess: () => { setOpen(false); form.reset(); }, onError: (e) => applyFieldErrors(e, form.setError, ["reason"]) },
    ),
  );
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild><Button variant="ghost" size="sm"><CalendarClock /> Schedule</Button></DialogTrigger>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Own schedule for {jobKey}</DialogTitle>
            <DialogDescription>Now: {schedule}. A cron runs in the marketplace&apos;s time zone. The job refuses schedules faster than it allows.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <FormTextField control={form.control} name="when" label="Every" placeholder="15m, 2h or 0 30 3 * * *" />
            <FormTextField control={form.control} name="reason" label="Reason" multiline />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" disabled={mutation.isPending}>{mutation.isPending ? "Saving…" : "Save schedule"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

export function PauseMarketplaceJobDialog({ tenantId, jobKey }: { tenantId: string; jobKey: string }) {
  const [open, setOpen] = useState(false);
  const mutation = useMarketplaceJobAction(tenantId, marketplaceAPI.pauseJob);
  const form = useForm<PauseInput>({ resolver: zodResolver(pauseSchema), defaultValues: { reason: "", until: "" } });
  const submit = form.handleSubmit((v) =>
    mutation.mutate(
      { jobKey, body: { reason: v.reason, until: v.until ? new Date(v.until).toISOString() : null } },
      { onSuccess: () => { setOpen(false); form.reset(); } },
    ),
  );
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild><Button variant="ghost" size="sm"><Pause /> Pause</Button></DialogTrigger>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Pause {jobKey} for this marketplace?</DialogTitle>
            <DialogDescription>Other marketplaces keep running it. A run already going finishes.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <FormTextField control={form.control} name="until" label="Resume by itself at (optional)" type="datetime-local" />
            <FormTextField control={form.control} name="reason" label="Reason" multiline />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" disabled={mutation.isPending}>{mutation.isPending ? "Pausing…" : "Pause"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
