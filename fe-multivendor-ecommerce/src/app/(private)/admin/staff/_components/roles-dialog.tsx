"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useForm } from "react-hook-form";
import { FormCheckboxGroup } from "@/components/shared/form/form-checkbox-group";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { type Account, ASSIGNABLE_ROLES, type AssignableRole, type RolesChangeInput, rolesChangeSchema } from "../_schema/staff.schema";
import { useSetRoles } from "../_service/staff.query";
import { ROLE_OPTIONS } from "./create-account-dialog";

/** Store roles (owner, team) are not listed: they follow the store and are kept as they are. */
export function RolesDialog({ account, onClose }: { account: Account; onClose: () => void }) {
  const mutation = useSetRoles();
  const form = useForm<RolesChangeInput>({
    resolver: zodResolver(rolesChangeSchema),
    defaultValues: { roles: account.roles.filter((r): r is AssignableRole => (ASSIGNABLE_ROLES as readonly string[]).includes(r)), reason: "" },
  });
  const submit = form.handleSubmit((values) => mutation.mutate({ id: account.id, ...values }, { onSuccess: onClose }));
  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="sm:max-w-xl">
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Roles of {account.fullName}</DialogTitle>
            <DialogDescription>Takes effect at their next request. Store roles are kept as they are.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <FormCheckboxGroup control={form.control} name="roles" legend="Roles" options={ROLE_OPTIONS} />
            <FormTextField control={form.control} name="reason" label="Reason" multiline />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={onClose}>Cancel</Button>
            <Button type="submit" disabled={mutation.isPending}>{mutation.isPending ? "Saving…" : "Save roles"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
