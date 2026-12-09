import { TeamView } from "./_components/team-view";

export const metadata = { title: "Team" };

export default async function Page({ params }: PageProps<"/seller/[vendorId]/team">) {
  const { vendorId } = await params;
  return <TeamView vendorId={vendorId} />;
}
