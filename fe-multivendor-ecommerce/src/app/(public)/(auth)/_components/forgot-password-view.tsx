"use client";

import Link from "next/link";
import { useState } from "react";
import { publicRoutePath } from "@/config/route-paths";
import { AuthCard } from "./auth-card";
import { ForgotPasswordRequestForm } from "./forgot-password-request-form";
import { ResetPasswordForm } from "./reset-password-form";

export function ForgotPasswordView() {
  const [email, setEmail] = useState<string | null>(null);
  return (
    <AuthCard
      title={email ? "Check your email" : "Reset your password"}
      description={email ? `If an account uses ${email}, we sent it a 6-digit code. It works for 10 minutes.` : "Enter your email and we will send you a code."}
      footer={<Link href={publicRoutePath.login} className="text-primary hover:underline">Back to sign in</Link>}
    >
      {email ? <ResetPasswordForm email={email} onStartOver={() => setEmail(null)} /> : <ForgotPasswordRequestForm onSent={setEmail} />}
    </AuthCard>
  );
}
