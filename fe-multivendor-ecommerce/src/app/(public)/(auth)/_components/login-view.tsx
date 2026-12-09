import Link from "next/link";
import { Suspense } from "react";
import { publicRoutePath } from "@/config/route-paths";
import { siteConfig } from "@/config/site";
import { getSite } from "@/lib/auth/session.server";
import { AuthCard } from "./auth-card";
import { LoginForm } from "./login-form";

export async function LoginView() {
  const site = await getSite();
  const isPlatform = site.kind === "platform";
  return (
    <AuthCard
      title={isPlatform ? siteConfig.platformName : "Welcome back"}
      description={isPlatform ? "Sign in to manage marketplaces, plans and billing." : "Sign in to your account."}
      footer={
        !isPlatform && (
          <>
            New here? <Link href={publicRoutePath.register} className="text-primary hover:underline">Create an account</Link>
          </>
        )
      }
    >
      <Suspense>
        <LoginForm />
      </Suspense>
    </AuthCard>
  );
}
