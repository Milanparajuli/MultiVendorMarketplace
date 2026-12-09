"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { type StatusChangeInput, statusChangeSchema } from "../_schema/marketplace.schema";

interface ReasonDialogProps {
  trigger: React.ReactNode;
  title: string;
  description: string;
  confirmLabel: string;
  destructive?: boolean;
  isPending: boolean;
  /** Resolve the promise when done: the dialog closes on success and stays open (with the toast) on failure. */
  onSubmit: (reason: string) => Promise<unknown>;
}

/** Lifecycle actions on a marketplace each need a reason, kept in its history. */
export function ReasonDialog({ trigger, title, description, confirmLabel, destructive, isPending, onSubmit }: ReasonDialogProps) {
  const [open, setOpen] = useState(false);
  const form = useForm<StatusChangeInput>({ resolver: zodResolver(statusChangeSchema), defaultValues: { reason: "" } });
  const submit = form.handleSubmit(async ({ reason }) => {
    try {
      await onSubmit(reason);
      setOpen(false);
      form.reset();
    } catch {
      // The global toast explained the failure.
    }
  });
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild>{trigger}</DialogTrigger>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>{title}</DialogTitle>
            <DialogDescription>{description}</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <FormTextField control={form.control} name="reason" label="Reason" multiline placeholder="Kept in the marketplace's history" />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" variant={destructive ? "destructive" : "default"} disabled={isPending}>{isPending ? "Saving…" : confirmLabel}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
