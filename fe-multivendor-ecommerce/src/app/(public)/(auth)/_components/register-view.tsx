import Link from "next/link";
import { notFound } from "next/navigation";
import { publicRoutePath } from "@/config/route-paths";
import { getSite } from "@/lib/auth/session.server";
import { AuthCard } from "./auth-card";
import { RegisterForm } from "./register-form";

export async function RegisterView() {
  // Platform accounts are never self-created.
  if ((await getSite()).kind === "platform") notFound();
  return (
    <AuthCard
      title="Create your account"
      description="We will email you a code to confirm your address."
      footer={<>Already have an account? <Link href={publicRoutePath.login} className="text-primary hover:underline">Sign in</Link></>}
    >
      <RegisterForm />
    </AuthCard>
  );
}
