"use client";

import Link from "next/link";
import { PageHeader } from "@/components/layout/page-header";
import { privateRoutePath } from "@/config/route-paths";
import { useAuth } from "@/providers/auth-context";
import { OrderList } from "./order-list";

export function AccountOverviewView() {
  const { user } = useAuth();
  return (
    <>
      <PageHeader title={user ? `Hello, ${user.fullName.split(" ")[0]}` : "Your account"} description="Your recent orders." />
      {user && !user.emailVerified && (
        <p className="rounded-xl border bg-card px-4 py-3 text-sm">
          Your email address is not verified yet. <Link className="text-primary underline" href={privateRoutePath.account.security}>Verify it</Link> so you can recover your account.
        </p>
      )}
      <OrderList size={5} more={false} />
      <Link href={privateRoutePath.account.orders} className="self-start text-sm text-primary hover:underline">All orders</Link>
    </>
  );
}
