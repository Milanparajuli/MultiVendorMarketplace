"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { FormCheckboxGroup } from "@/components/shared/form/form-checkbox-group";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { emailAddress } from "@/lib/forms/validators";
import { GRANTABLE, PERMISSION_LABEL } from "../../../_constants/seller.constants";
import { teamAPI } from "../_service/team.api";
import { type Member, useTeamMutation } from "../_service/team.query";

const schema = z.object({ email: emailAddress, permissions: z.array(z.string()).min(1, "Give at least one") });
type MemberForm = z.infer<typeof schema>;
const OPTIONS = GRANTABLE.map((p) => ({ value: p, label: PERMISSION_LABEL[p].label, description: PERMISSION_LABEL[p].description }));

/** Add someone (they need an account on this marketplace) or change what a member may do. */
export function MemberDialog({ vendorId, member, onClose }: { vendorId: string; member?: Member; onClose: () => void }) {
  const add = useTeamMutation(vendorId, teamAPI.addMember, (body: MemberForm) => ({ body }));
  const update = useTeamMutation(vendorId, teamAPI.setPermissions, (v: MemberForm) => ({ pathParams: { memberId: member?.id ?? "" }, body: { permissions: v.permissions } }));
  const mutation = member ? update : add;
  const form = useForm<MemberForm>({ resolver: zodResolver(schema), defaultValues: { email: member?.email ?? "", permissions: member?.permissions ?? ["MANAGE_ORDERS"] } });
  const submit = form.handleSubmit((v) => mutation.mutate(v, { onSuccess: onClose, onError: (e) => applyFieldErrors(e, form.setError, ["email", "permissions"]) }));
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>{member ? `What ${member.email} can do` : "Add a team member"}</DialogTitle>
            <DialogDescription>{member ? "Changes apply at their next page load." : "They need an account on this marketplace. Store profile, payouts and the team stay with you."}</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            {!member && <FormTextField control={form.control} name="email" label="Their email" type="email" />}
            <FormCheckboxGroup control={form.control} name="permissions" legend="They can manage" options={OPTIONS} />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={onClose}>Cancel</Button>
            <Button type="submit" disabled={mutation.isPending}>{mutation.isPending ? "Saving…" : member ? "Save" : "Add"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
