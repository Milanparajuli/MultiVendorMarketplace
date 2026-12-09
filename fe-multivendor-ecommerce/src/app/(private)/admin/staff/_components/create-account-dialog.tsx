"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { UserPlus, Wand2 } from "lucide-react";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { FormCheckboxGroup } from "@/components/shared/form/form-checkbox-group";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { generatePassword } from "@/lib/forms/generate-password";
import { ROLE_HELP, ROLE_LABEL } from "../_constants/staff.constants";
import { ASSIGNABLE_ROLES, type CreateAccountInput, createAccountSchema } from "../_schema/staff.schema";
import { useCreateAccount } from "../_service/staff.query";

export const ROLE_OPTIONS = ASSIGNABLE_ROLES.map((r) => ({ value: r, label: ROLE_LABEL[r], description: ROLE_HELP[r] }));

export function CreateAccountDialog() {
  const [open, setOpen] = useState(false);
  const mutation = useCreateAccount();
  const form = useForm<CreateAccountInput>({
    resolver: zodResolver(createAccountSchema),
    defaultValues: { fullName: "", email: "", phone: "", password: "", roles: ["MODERATOR"] },
  });
  const submit = form.handleSubmit((values) =>
    mutation.mutate(values, {
      onSuccess: () => { setOpen(false); form.reset(); },
      onError: (error) => applyFieldErrors(error, form.setError, ["fullName", "email", "phone", "password", "roles"]),
    }),
  );
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild>
        <Button><UserPlus /> New account</Button>
      </DialogTrigger>
      <DialogContent className="sm:max-w-xl">
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>New account</DialogTitle>
            <DialogDescription>For staff, or a customer you sign up on their behalf. Give them the password over a secure channel.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <div className="grid gap-5 sm:grid-cols-2">
              <FormTextField control={form.control} name="fullName" label="Full name" autoComplete="off" />
              <FormTextField control={form.control} name="email" label="Email" type="email" autoComplete="off" />
              <FormTextField control={form.control} name="phone" label="Phone (optional)" type="tel" placeholder="+9779812345678" />
              <div className="grid gap-2">
                <FormTextField control={form.control} name="password" label="Password" autoComplete="new-password" />
                <Button
                  type="button" variant="outline" size="sm" className="justify-self-start"
                  onClick={() => { form.setValue("password", generatePassword(), { shouldValidate: true }); toast.info("Password generated: copy it now."); }}
                >
                  <Wand2 /> Generate
                </Button>
              </div>
            </div>
            <FormCheckboxGroup control={form.control} name="roles" legend="Roles" options={ROLE_OPTIONS} />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" disabled={mutation.isPending}>{mutation.isPending ? "Creating…" : "Create account"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
