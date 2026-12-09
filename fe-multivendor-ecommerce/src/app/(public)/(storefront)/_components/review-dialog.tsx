"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useState } from "react";
import { Controller, useForm } from "react-hook-form";
import { z } from "zod";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { StarInput } from "@/components/shared/stars";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import type { Review } from "@/lib/reviews/reviews";
import { useReviewMutation, writeReview } from "../_service/review.query";

const schema = z.object({
  rating: z.number().int().min(1, "Choose 1 to 5 stars").max(5),
  title: z.string().trim().max(120, "At most 120 characters").regex(/^[^<>\p{Cc}]*$/u, "Remove < and > characters"),
  body: z.string().trim().max(2000, "At most 2000 characters").regex(/^[^<>]*$/, "Remove < and > characters"),
});
type ReviewForm = z.infer<typeof schema>;

export function ReviewDialog({ productId, productTitle, review, trigger }: { productId: string; productTitle: string; review: Review | null; trigger: React.ReactNode }) {
  const [open, setOpen] = useState(false);
  const save = useReviewMutation(productId, writeReview(productId));
  const form = useForm<ReviewForm>({
    resolver: zodResolver(schema),
    values: { rating: review?.rating ?? 0, title: review?.title ?? "", body: review?.body ?? "" },
  });
  const submit = form.handleSubmit((v) =>
    save.mutate({ rating: v.rating, title: v.title || null, body: v.body || null }, {
      onSuccess: () => setOpen(false),
      onError: (e) => applyFieldErrors(e, form.setError, ["rating", "title", "body"]),
    }),
  );
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild>{trigger}</DialogTrigger>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>{review ? "Edit your review" : "Write a review"}</DialogTitle>
            <DialogDescription>{productTitle}. Your first name and initial are shown with it.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <Controller control={form.control} name="rating" render={({ field, fieldState }) => (
              <div className="grid gap-1">
                <StarInput value={field.value} onChange={field.onChange} invalid={Boolean(fieldState.error)} />
                {fieldState.error && <p className="text-sm text-destructive">{fieldState.error.message}</p>}
              </div>
            )} />
            <FormTextField control={form.control} name="title" label="Headline (optional)" placeholder="What stood out?" />
            <FormTextField control={form.control} name="body" label="Your review (optional)" multiline placeholder="Quality, fit, delivery: what should other shoppers know?" />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" disabled={save.isPending}>{save.isPending ? "Posting…" : "Post review"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
