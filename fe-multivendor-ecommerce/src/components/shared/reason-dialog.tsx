"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { z } from "zod";

interface ReasonDialogProps {
  /** Without a trigger, open it from elsewhere: render it with defaultOpen and close it in onOpenChange. */
  defaultOpen?: boolean;
  onOpenChange?: (open: boolean) => void;
  /** Bounds of the API's reason field. */
  minLength?: number;
  maxLength?: number;
  label?: string;
  placeholder?: string;
  trigger?: React.ReactNode;
  title: string;
  description: string;
  confirmLabel: string;
  destructive?: boolean;
  isPending: boolean;
  /** Resolve the promise when done: the dialog closes on success and stays open (with the toast) on failure. */
  onSubmit: (reason: string) => Promise<unknown>;
}

const reasonSchema = (min: number, max: number) =>
  z.object({
    reason: z.string().trim().min(min, min > 1 ? `Give a reason of at least ${min} characters` : "Give a reason").max(max, `Use at most ${max} characters`)
      .regex(/^[^<>]*$/, "Remove < and > characters"),
  });

/** An action that needs a written reason (kept in the record's history): suspend, reject, disable and so on. */
export function ReasonDialog({
  trigger, defaultOpen = false, onOpenChange, title, description, confirmLabel, destructive, isPending, onSubmit,
  minLength = 5, maxLength = 500, label = "Reason", placeholder = "Kept in the history",
}: ReasonDialogProps) {
  const [open, setOpenState] = useState(defaultOpen);
  const setOpen = (next: boolean) => {
    setOpenState(next);
    onOpenChange?.(next);
  };
  const form = useForm<{ reason: string }>({ resolver: zodResolver(reasonSchema(minLength, maxLength)), defaultValues: { reason: "" } });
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
      {trigger && <DialogTrigger asChild>{trigger}</DialogTrigger>}
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>{title}</DialogTitle>
            <DialogDescription>{description}</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <FormTextField control={form.control} name="reason" label={label} multiline placeholder={placeholder} />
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
