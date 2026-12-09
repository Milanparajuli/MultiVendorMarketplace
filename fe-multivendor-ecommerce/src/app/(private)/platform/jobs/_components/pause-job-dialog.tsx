"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { Pause } from "lucide-react";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { type PauseInput, pauseSchema } from "../_schema/job.schema";
import { usePauseJob } from "../_service/job.query";

export function PauseJobDialog({ jobKey }: { jobKey: string }) {
  const [open, setOpen] = useState(false);
  const mutation = usePauseJob();
  const form = useForm<PauseInput>({ resolver: zodResolver(pauseSchema), defaultValues: { reason: "", until: "" } });
  const submit = form.handleSubmit((values) => mutation.mutate({ jobKey, ...values }, { onSuccess: () => { setOpen(false); form.reset(); } }));
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild>
        <Button variant="outline" size="sm"><Pause /> Pause everywhere</Button>
      </DialogTrigger>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Pause {jobKey} in every marketplace?</DialogTitle>
            <DialogDescription>Runs stop until you resume it, or until the time you set. Runs already going finish.</DialogDescription>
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
