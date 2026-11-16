import type { Primitive } from "type-fest";
import type { ApiDetailType, RequestDataType } from "./api-types";
import { RequestBodyType, RequestMethod } from "./api-types";

const isServer = typeof window === "undefined";

export const getBaseUrl = () => (isServer ? process.env.API_BASE_URL! : "/api/proxy");

export const sanitizeApiController = (
  detail: ApiDetailType,
  pathVariables?: GenericObj<Primitive>,
) => {
  if (!pathVariables) return detail;
  const controllerName = Object.entries(pathVariables).reduce(
    (result, [key, value]) => result.replace(`{${key}}`, encodeURIComponent(String(value))),
    detail.controllerName,
  );
  return { ...detail, controllerName };
};

export const buildUrl = (
  detail: ApiDetailType,
  params?: Record<string, Primitive | Primitive[]>,
) => {
  const query = new URLSearchParams();
  Object.entries(params ?? {}).forEach(([key, value]) => {
    (Array.isArray(value) ? value : [value]).forEach((item) => {
      if (item !== undefined && item !== null && item !== "") query.append(key, String(item));
    });
  });
  const queryString = query.toString();
  return `${detail.baseUrl ?? getBaseUrl()}${detail.controllerName}${queryString ? `?${queryString}` : ""}`;
};

export const buildHeaders = async (detail: ApiDetailType, extra: HeadersInit = {}) => {
  const headers = new Headers({ Accept: "application/json" });
  if (detail.requestMethod !== RequestMethod.GET) headers.set("Content-Type", "application/json");
  new Headers(extra).forEach((value, key) => headers.set(key, value));
  return headers;
};

export const buildBody = (detail: ApiDetailType, data?: RequestDataType): BodyInit | undefined =>
  data && detail.requestMethod !== RequestMethod.GET ? JSON.stringify(data) : undefined;

export const getCacheOptions = (detail: ApiDetailType): RequestInit =>
  isServer && detail.requestBodyType === RequestBodyType.NO_AUTH && detail.revalidate !== undefined
    ? { next: { revalidate: detail.revalidate, tags: detail.tags } }
    : { cache: "no-store" };
