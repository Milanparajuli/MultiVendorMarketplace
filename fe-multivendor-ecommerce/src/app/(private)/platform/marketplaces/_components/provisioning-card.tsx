import { CheckCircle2, Loader2 } from "lucide-react";
import { Progress } from "@/components/ui/progress";
import { SERVICE_LABEL } from "../_constants/marketplace.constants";
import type { Tenant } from "../_schema/marketplace.schema";

/** Shown while the services prepare the new marketplace's data; the page polls until it is ACTIVE. */
export function ProvisioningCard({ tenant }: { tenant: Tenant }) {
  const total = tenant.readyServices.length + tenant.pendingServices.length;
  const percent = total === 0 ? 0 : Math.round((tenant.readyServices.length / total) * 100);
  const services = [
    ...tenant.readyServices.map((name) => ({ name, ready: true })),
    ...tenant.pendingServices.map((name) => ({ name, ready: false })),
  ].sort((a, b) => a.name.localeCompare(b.name));
  return (
    <section className="space-y-4 rounded-2xl border border-primary/30 bg-primary/5 p-5" aria-live="polite">
      <div className="flex items-center justify-between gap-4">
        <div>
          <h2 className="font-medium">Setting up {tenant.name}</h2>
          <p className="text-sm text-muted-foreground">Each service is preparing its data. This usually takes a few seconds; the page updates by itself.</p>
        </div>
        <span className="text-2xl font-semibold tabular-nums text-primary">{percent}%</span>
      </div>
      <Progress value={percent} />
      <ul className="grid gap-2 text-sm sm:grid-cols-2 lg:grid-cols-4">
        {services.map(({ name, ready }) => (
          <li key={name} className="flex items-center gap-2">
            {ready ? <CheckCircle2 className="size-4 text-emerald-600" /> : <Loader2 className="size-4 animate-spin text-muted-foreground" />}
            <span className={ready ? undefined : "text-muted-foreground"}>{SERVICE_LABEL[name] ?? name}</span>
          </li>
        ))}
      </ul>
    </section>
  );
}
