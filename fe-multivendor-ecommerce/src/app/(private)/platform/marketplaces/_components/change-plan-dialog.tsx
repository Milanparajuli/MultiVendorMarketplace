"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { FormSelectField } from "@/components/shared/form/form-select-field";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { formatCurrency } from "@/lib/utils";
import type { Plan } from "../../_schema/platform.schema";
import { type ChangePlanInput, changePlanSchema, type Tenant } from "../_schema/marketplace.schema";
import { marketplaceAPI } from "../_service/marketplace.api";
import { useTenantMutation } from "../_service/marketplace.query";

export function ChangePlanDialog({ tenant, plans }: { tenant: Tenant; plans: Plan[] }) {
  const [open, setOpen] = useState(false);
  const mutation = useTenantMutation<ChangePlanInput>(tenant.id, marketplaceAPI.changePlan, (body) => ({ body }));
  const form = useForm<ChangePlanInput>({ resolver: zodResolver(changePlanSchema), defaultValues: { planCode: "", reason: "" } });
  const options = plans
    .filter((plan) => plan.active && plan.code !== tenant.plan.code)
    .map((plan) => ({ value: plan.code, label: `${plan.name} · ${formatCurrency(plan.monthlyPrice)} a month` }));
  const submit = form.handleSubmit((body) => mutation.mutate(body, { onSuccess: () => { setOpen(false); form.reset(); } }));
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild>
        <Button variant="outline" size="sm" disabled={tenant.status === "TERMINATED"}>Change plan</Button>
      </DialogTrigger>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Change plan</DialogTitle>
            <DialogDescription>Features and limits follow the new plan within seconds. Overrides stay in place.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <FormSelectField control={form.control} name="planCode" label="New plan" options={options} placeholder={options.length ? "Choose a plan" : "No other active plan"} />
            <FormTextField control={form.control} name="reason" label="Reason" multiline />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" disabled={mutation.isPending}>{mutation.isPending ? "Saving…" : "Change plan"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
