"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { Gavel } from "lucide-react";
import { useState } from "react";
import { useForm, useWatch } from "react-hook-form";
import { z } from "zod";
import { FormSelectField } from "@/components/shared/form/form-select-field";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import type { StoreDetail } from "../../_schema/admin-shared.schema";
import { useStoreAction } from "../_service/store.query";

const schema = z
  .object({ decision: z.enum(["APPROVE", "REQUEST_INFO", "REJECT"]), reason: z.string().trim().max(1000).regex(/^[^<>]*$/, "Remove < and > characters") })
  .refine((v) => v.decision === "APPROVE" || v.reason.length >= 5, { path: ["reason"], message: "Tell the applicant why, in at least 5 characters" });
type ReviewForm = z.infer<typeof schema>;

const OPTIONS = [
  { value: "APPROVE", label: "Approve: the store opens" },
  { value: "REQUEST_INFO", label: "Ask for more information" },
  { value: "REJECT", label: "Reject the application" },
];

export function ReviewDialog({ store, hasVerifiedPayout }: { store: StoreDetail; hasVerifiedPayout: boolean | undefined }) {
  const [open, setOpen] = useState(false);
  const action = useStoreAction(store.id);
  const form = useForm<ReviewForm>({ resolver: zodResolver(schema), defaultValues: { decision: "APPROVE", reason: "" } });
  const decision = useWatch({ control: form.control, name: "decision" });
  const submit = form.handleSubmit((v) => action.mutate({ action: "review", decision: v.decision, reason: v.reason }, { onSuccess: () => { setOpen(false); form.reset(); } }));
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild><Button size="sm"><Gavel /> Review application</Button></DialogTrigger>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Review {store.businessName}</DialogTitle>
            <DialogDescription>The applicant is notified of your decision{decision === "APPROVE" ? "" : " and your reason"}.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <FormSelectField control={form.control} name="decision" label="Decision" options={OPTIONS} />
            {decision === "APPROVE" && hasVerifiedPayout === false && (
              <p className="rounded-lg bg-amber-500/10 px-3 py-2 text-sm text-amber-800 dark:text-amber-300">
                A store can be approved only once finance has verified one of its payout accounts.
              </p>
            )}
            <FormTextField control={form.control} name="reason" label={decision === "APPROVE" ? "Note (optional)" : "Reason"} multiline placeholder={decision === "REQUEST_INFO" ? "What should they add or change?" : undefined} />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" variant={decision === "REJECT" ? "destructive" : "default"} disabled={action.isPending}>{action.isPending ? "Saving…" : "Send decision"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
