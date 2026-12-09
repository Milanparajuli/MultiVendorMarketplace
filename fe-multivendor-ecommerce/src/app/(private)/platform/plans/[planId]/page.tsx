import { PlanEditorView } from "../_components/plan-editor-view";

export const metadata = { title: "Edit plan" };

export default async function Page({ params }: PageProps<"/platform/plans/[planId]">) {
  const { planId } = await params;
  return <PlanEditorView planId={planId} />;
}
