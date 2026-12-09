"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { MessageSquareReply } from "lucide-react";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import type { Review } from "@/lib/reviews/reviews";

const schema = z.object({ text: z.string().trim().min(2, "Write a reply").max(1000, "At most 1000 characters").regex(/^[^<>]*$/, "Remove < and > characters") });

export function ReplyDialog({ review, isPending, onReply }: { review: Review; isPending: boolean; onReply: (text: string) => Promise<unknown> }) {
  const [open, setOpen] = useState(false);
  const form = useForm<z.infer<typeof schema>>({ resolver: zodResolver(schema), values: { text: review.reply ?? "" } });
  const submit = form.handleSubmit((v) => onReply(v.text).then(() => setOpen(false), (e) => applyFieldErrors(e, form.setError, ["text"])));
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild><Button variant="ghost" size="sm"><MessageSquareReply /> {review.reply ? "Edit reply" : "Reply"}</Button></DialogTrigger>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Reply to {review.reviewerName}</DialogTitle>
            <DialogDescription>Shown under the review on the product page, for every shopper to read.</DialogDescription>
          </DialogHeader>
          <FieldGroup><FormTextField control={form.control} name="text" label="Reply" multiline /></FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" disabled={isPending}>{isPending ? "Posting…" : "Post reply"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
