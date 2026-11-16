import "server-only";

import { cookies } from "next/headers";
import { redirect } from "next/navigation";
import { publicRoutePath } from "@/router";

export async function getServerAccessToken() {
  return (await cookies()).get("access_token")?.value;
}

export async function getSession() {
  return (await cookies()).get("access_token")?.value ? { authenticated: true } : null;
}

export async function requireSession() {
  if (!(await getSession())) redirect(publicRoutePath.login);
}
