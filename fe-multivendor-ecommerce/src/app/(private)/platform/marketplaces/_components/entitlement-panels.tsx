"use client";

import { Check, Minus } from "lucide-react";
import { formatNumber } from "@/lib/utils";
import { FEATURE_LABEL, QUOTA_LABEL, SETTING_LABEL } from "../../_constants/platform.constants";
import type { Catalogue, Plan } from "../../_schema/platform.schema";
import { formatSettingValue } from "../../_schema/setting-value";
import type { Tenant, TenantOverride } from "../_schema/marketplace.schema";
import { marketplaceAPI } from "../_service/marketplace.api";
import { OverrideListHeader, OverrideRow } from "./override-row";

interface PanelProps {
  tenant: Tenant;
  catalogue: Catalogue;
  plan: Plan | undefined;
}

const findOverride = (tenant: Tenant, kind: TenantOverride["kind"], name: string) =>
  tenant.overrides.find((o) => o.kind === kind && o.name === name);

const onOff = (on: boolean) =>
  on ? (
    <span className="inline-flex items-center gap-1 text-emerald-700 dark:text-emerald-400"><Check className="size-4" /> On</span>
  ) : (
    <span className="inline-flex items-center gap-1 text-muted-foreground"><Minus className="size-4" /> Off</span>
  );

const limitText = (limit: number | undefined) => (limit === undefined ? "Unlimited" : formatNumber(limit));

export function FeaturesPanel({ tenant, catalogue, plan }: PanelProps) {
  return (
    <div className="divide-y">
      <OverrideListHeader />
      {catalogue.features.map(({ feature, requires, description }) => {
        const on = tenant.entitlements.features.includes(feature);
        return (
          <OverrideRow
            key={feature}
            tenant={tenant}
            target={{ kind: "FEATURE", name: feature, label: FEATURE_LABEL[feature], enabled: on }}
            description={requires ? `${description} Needs ${FEATURE_LABEL[requires]}.` : description}
            planValue={plan ? (plan.features.includes(feature) ? "On" : "Off") : "—"}
            effectiveValue={onOff(on)}
            override={findOverride(tenant, "FEATURE", feature)}
            clearApi={marketplaceAPI.clearFeature}
          />
        );
      })}
    </div>
  );
}

export function LimitsPanel({ tenant, catalogue, plan }: PanelProps) {
  return (
    <div className="divide-y">
      <OverrideListHeader />
      {catalogue.quotas.map(({ quota, description }) => {
        const limit = tenant.entitlements.limits[quota];
        return (
          <OverrideRow
            key={quota}
            tenant={tenant}
            target={{ kind: "LIMIT", name: quota, label: QUOTA_LABEL[quota], limit: limit ?? null }}
            description={description}
            planValue={plan ? limitText(plan.limits[quota]) : "—"}
            effectiveValue={limitText(limit)}
            override={findOverride(tenant, "LIMIT", quota)}
            clearApi={marketplaceAPI.clearLimit}
          />
        );
      })}
    </div>
  );
}

export function SettingsPanel({ tenant, catalogue, plan }: PanelProps) {
  return (
    <div className="divide-y">
      <OverrideListHeader />
      {catalogue.settings.map((meta) => {
        const value = tenant.entitlements.settings[meta.setting];
        return (
          <OverrideRow
            key={meta.setting}
            tenant={tenant}
            target={{ kind: "SETTING", name: meta.setting, label: SETTING_LABEL[meta.setting], meta, value }}
            description={meta.description}
            planValue={formatSettingValue(meta, plan?.settings[meta.setting] ?? meta.defaultValue)}
            effectiveValue={formatSettingValue(meta, value)}
            override={findOverride(tenant, "SETTING", meta.setting)}
            clearApi={marketplaceAPI.clearSetting}
          />
        );
      })}
    </div>
  );
}
