"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { Ban, X } from "lucide-react";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { PageHeader } from "@/components/layout/page-header";
import { EmptyState } from "@/components/shared/empty-state";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { hasAnyRole } from "@/lib/auth/session-user";
import { useAuth } from "@/providers/auth-context";
import { useAddTerm, useRemoveTerm, useTerms } from "../_service/term.query";

const schema = z.object({ term: z.string().trim().min(2, "At least 2 characters").max(60).regex(/^[^<>\p{Cc}]*$/u, "Remove < and > characters") });

export function TermsView() {
  const { user } = useAuth();
  const canEdit = hasAnyRole(user, "ADMIN");
  const terms = useTerms();
  const add = useAddTerm();
  const remove = useRemoveTerm();
  const form = useForm<{ term: string }>({ resolver: zodResolver(schema), defaultValues: { term: "" } });
  const submit = form.handleSubmit(({ term }) =>
    add.mutate(term, { onSuccess: () => form.reset(), onError: (e) => applyFieldErrors(e, form.setError, ["term"]) }),
  );
  return (
    <>
      <PageHeader title="Prohibited terms" description="A listing containing any of these words or phrases cannot be submitted. Matching ignores case and accents and looks at whole words." />
      <div className="grid gap-5 rounded-2xl border bg-card p-5 shadow-sm">
        {canEdit && (
          <form onSubmit={submit} noValidate className="flex flex-col gap-2 sm:flex-row sm:items-start">
            <div className="flex-1"><FormTextField control={form.control} name="term" label="Add a word or phrase" placeholder="e.g. counterfeit" /></div>
            <Button type="submit" className="sm:mt-6" disabled={add.isPending}>Add</Button>
          </form>
        )}
        {terms.isLoading && <Skeleton className="h-16" />}
        {terms.data?.length === 0 && <EmptyState icon={Ban} title="Nothing is prohibited yet" className="py-6" />}
        <ul className="flex flex-wrap gap-2">
          {terms.data?.map((t) => (
            <li key={t.id}>
              <Badge variant="secondary" className="h-8 gap-1 rounded-full pr-1 pl-3 text-sm font-normal">
                {t.term}
                {canEdit && (
                  <Button variant="ghost" size="icon-xs" className="rounded-full" aria-label={`Remove ${t.term}`} disabled={remove.isPending} onClick={() => remove.mutate(t.id)}>
                    <X />
                  </Button>
                )}
              </Badge>
            </li>
          ))}
        </ul>
      </div>
    </>
  );
}
