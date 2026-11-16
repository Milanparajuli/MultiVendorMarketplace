export { privateRoutePath, PRIVATE_PATH_PREFIXES } from "./private-route.path";
export { publicRoutePath } from "./public-route.path";

export function buildPath(
  path: string,
  params: Record<string, string | number>,
): string {
  return Object.entries(params).reduce(
    (result, [key, value]) => result.replace(`:${key}`, encodeURIComponent(String(value))),
    path,
  );
}
