import { PageHeader } from "@/components/layout/page-header";
import { JobRunsTable } from "./job-runs-table";
import { JobsList } from "./jobs-list";

export function JobsView() {
  return (
    <>
      <PageHeader title="Background jobs" description="Scheduled work each marketplace runs: expiring orders, payment reviews, clean-ups. Pause one everywhere if it misbehaves." />
      <JobsList />
      <JobRunsTable />
    </>
  );
}
