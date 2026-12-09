"use client";

import { PageHeader } from "@/components/layout/page-header";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { useAuth } from "@/providers/auth-context";
import { DevicesCard } from "./devices-card";
import { EmailCard } from "./email-card";
import { PasswordCard } from "./password-card";
import { ProfileCard } from "./profile-card";

export function SecurityView() {
  const { user } = useAuth();
  if (!user) return <PageSkeleton />;
  return (
    <>
      <PageHeader title="Account and security" />
      <ProfileCard user={user} />
      <EmailCard user={user} />
      <PasswordCard />
      <DevicesCard />
    </>
  );
}
