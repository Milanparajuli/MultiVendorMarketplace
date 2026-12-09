"use client";

import { Ban, Clock, Play, XCircle } from "lucide-react";
import { Button } from "@/components/ui/button";
import type { Tenant } from "../_schema/marketplace.schema";
import { marketplaceAPI } from "../_service/marketplace.api";
import { useTenantMutation } from "../_service/marketplace.query";
import { ReasonDialog } from "@/components/shared/reason-dialog";

/** The status changes a super-admin can make from the marketplace's current state. */
export function LifecycleActions({ tenant }: { tenant: Tenant }) {
  const toBody = (reason: string) => ({ body: { reason } });
  const suspend = useTenantMutation(tenant.id, marketplaceAPI.suspend, toBody);
  const overdue = useTenantMutation(tenant.id, marketplaceAPI.markOverdue, toBody);
  const reinstate = useTenantMutation(tenant.id, marketplaceAPI.reinstate, toBody);
  const terminate = useTenantMutation(tenant.id, marketplaceAPI.terminate, toBody);
  const s = tenant.status;
  if (s === "PROVISIONING" || s === "TERMINATED") return null;
  return (
    <>
      {(s === "SUSPENDED" || s === "OVERDUE") && (
        <ReasonDialog
          trigger={<Button size="sm"><Play /> Reinstate</Button>}
          title={`Reinstate ${tenant.name}?`}
          description="It opens again for customers, stores and staff at once."
          confirmLabel="Reinstate"
          isPending={reinstate.isPending}
          onSubmit={reinstate.mutateAsync}
        />
      )}
      {s === "ACTIVE" && (
        <ReasonDialog
          trigger={<Button variant="outline" size="sm"><Clock /> Mark overdue</Button>}
          title={`Mark ${tenant.name} overdue?`}
          description="Records that payment is due. It keeps trading until you reinstate or suspend it."
          confirmLabel="Mark overdue"
          isPending={overdue.isPending}
          onSubmit={overdue.mutateAsync}
        />
      )}
      {s !== "SUSPENDED" && (
        <ReasonDialog
          trigger={<Button variant="outline" size="sm"><Ban /> Suspend</Button>}
          title={`Suspend ${tenant.name}?`}
          description="Every request to it is refused until you reinstate it. Nothing is deleted."
          confirmLabel="Suspend"
          destructive
          isPending={suspend.isPending}
          onSubmit={suspend.mutateAsync}
        />
      )}
      <ReasonDialog
        trigger={<Button variant="destructive" size="sm"><XCircle /> Close for good</Button>}
        title={`Close ${tenant.name} for good?`}
        description="This cannot be undone. The marketplace stops for everyone and cannot be reinstated."
        confirmLabel="Close marketplace"
        destructive
        isPending={terminate.isPending}
        onSubmit={terminate.mutateAsync}
      />
    </>
  );
}
