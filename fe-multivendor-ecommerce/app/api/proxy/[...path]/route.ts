import { cookies } from "next/headers";
import { NextRequest } from "next/server";
import { env } from "@/config/env";

async function forward(request: NextRequest, path: string[]) {
  const token = (await cookies()).get("access_token")?.value;
  const headers = new Headers(request.headers);
  headers.delete("host");
  if (token) headers.set("Authorization", `Bearer ${token}`);
  return fetch(`${env.API_BASE_URL}/${path.join("/")}${request.nextUrl.search}`, {
    method: request.method,
    headers,
    body: request.method === "GET" || request.method === "HEAD" ? undefined : await request.arrayBuffer(),
    cache: "no-store",
  });
}

export const GET = (request: NextRequest, context: { params: Promise<{ path: string[] }> }) => context.params.then(({ path }) => forward(request, path));
export const POST = GET;
export const PUT = GET;
export const PATCH = GET;
export const DELETE = GET;
