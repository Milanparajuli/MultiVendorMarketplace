"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { BadgeCheck, Globe, Trash2 } from "lucide-react";
import { useForm } from "react-hook-form";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { EmptyState } from "@/components/shared/empty-state";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { StatusBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { formatDateTime } from "@/lib/utils";
import { type DomainInput, domainSchema, type Tenant } from "../_schema/marketplace.schema";
import { marketplaceAPI } from "../_service/marketplace.api";
import { useTenantMutation } from "../_service/marketplace.query";

const DOMAIN_STATUS = {
  verified: { label: "Verified", tone: "success" as const },
  pending: { label: "Waiting for DNS", tone: "warning" as const },
};

export function DomainsPanel({ tenant }: { tenant: Tenant }) {
  const allowed = tenant.entitlements.features.includes("CUSTOM_DOMAIN");
  const add = useTenantMutation<DomainInput>(tenant.id, marketplaceAPI.addDomain, (body) => ({ body }));
  const verify = useTenantMutation<string>(tenant.id, marketplaceAPI.verifyDomain, (host) => ({ pathParams: { host } }));
  const remove = useTenantMutation<string>(tenant.id, marketplaceAPI.removeDomain, (host) => ({ pathParams: { host } }));
  const form = useForm<DomainInput>({ resolver: zodResolver(domainSchema), defaultValues: { host: "" } });
  const submit = form.handleSubmit((body) => add.mutate(body, { onSuccess: () => form.reset() }));

  return (
    <div className="grid gap-6">
      {!allowed && (
        <p className="rounded-xl bg-muted px-4 py-3 text-sm text-muted-foreground">
          Custom domains are not on this marketplace&apos;s plan. Change the plan, or override the Custom domain feature, to add one.
        </p>
      )}
      {tenant.domains.length === 0 ? (
        <EmptyState icon={Globe} title="No custom domains" description="The marketplace is reachable at its own address. A custom domain is optional." className="py-6" />
      ) : (
        <ul className="divide-y">
          {tenant.domains.map((domain) => (
            <li key={domain.host} className="flex flex-col gap-3 py-4 first:pt-0 md:flex-row md:items-center md:justify-between">
              <div className="min-w-0 space-y-1">
                <div className="flex items-center gap-2">
                  <p className="truncate font-medium">{domain.host}</p>
                  <StatusBadge value={domain.verifiedAt ? "verified" : "pending"} map={DOMAIN_STATUS} />
                </div>
                {domain.verifiedAt ? (
                  <p className="text-xs text-muted-foreground">Verified {formatDateTime(domain.verifiedAt)}</p>
                ) : (
                  <p className="text-xs break-all text-muted-foreground">
                    Add a DNS TXT record <code className="rounded bg-muted px-1">_mvm-verify.{domain.host}</code> with the value{" "}
                    <code className="rounded bg-muted px-1">{domain.verificationToken}</code>, then verify.
                  </p>
                )}
              </div>
              <div className="flex shrink-0 gap-1">
                {!domain.verifiedAt && (
                  <Button variant="outline" size="sm" disabled={verify.isPending} onClick={() => verify.mutate(domain.host)}>
                    <BadgeCheck /> Verify
                  </Button>
                )}
                <ConfirmDialog
                  trigger={<Button variant="ghost" size="icon-sm" aria-label={`Remove ${domain.host}`}><Trash2 /></Button>}
                  title={`Remove ${domain.host}?`}
                  description="Visitors to this domain will no longer reach the marketplace."
                  confirmLabel="Remove"
                  destructive
                  onConfirm={() => remove.mutate(domain.host)}
                />
              </div>
            </li>
          ))}
        </ul>
      )}
      {allowed && tenant.status !== "TERMINATED" && (
        <form onSubmit={submit} noValidate className="flex flex-col gap-2 border-t pt-4 sm:flex-row sm:items-start">
          <div className="flex-1">
            <FormTextField control={form.control} name="host" label="Add a domain" placeholder="shop.example.com" />
          </div>
          <Button type="submit" className="sm:mt-6" disabled={add.isPending}>{add.isPending ? "Adding…" : "Add domain"}</Button>
        </form>
      )}
    </div>
  );
}
