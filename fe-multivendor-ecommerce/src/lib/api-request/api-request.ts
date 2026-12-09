import axios from "axios";
import { type ApiDetail, type QueryParams, RequestBodyType } from "./api-types";
import { attachInterceptors } from "./interceptors";

/** The browser calls this app's own server, which forwards to the gateway (see app/api/gw). */
const instance = axios.create({
  baseURL: "/api/gw",
  timeout: 30_000,
  headers: { Accept: "application/json" },
  // Spring reads repeated keys (ids=a&ids=b), not brackets.
  paramsSerializer: { indexes: null },
});
attachInterceptors(instance);

export interface ApiRequestInput {
  apiDetails: ApiDetail;
  pathParams?: Record<string, string | number>;
  params?: QueryParams;
  body?: unknown;
  headers?: Record<string, string>;
  signal?: AbortSignal;
}

export async function apiRequest<T>(input: ApiRequestInput): Promise<BackendSuccessResponse<T>> {
  const { apiDetails } = input;
  const response = await instance.request<BackendSuccessResponse<T>>({
    url: fillPath(apiDetails.controllerName, input.pathParams),
    method: apiDetails.requestMethod,
    params: input.params,
    data: encodeBody(apiDetails.requestBodyType ?? RequestBodyType.JSON, input.body),
    headers: input.headers,
    signal: input.signal,
  });
  return response.data;
}

function fillPath(template: string, values: Record<string, string | number> = {}): string {
  return template.replace(/\{(\w+)\}/g, (_, name: string) => {
    const value = values[name];
    if (value === undefined) throw new Error(`Missing path parameter "${name}" for ${template}`);
    return encodeURIComponent(String(value));
  });
}

function encodeBody(type: RequestBodyType, body: unknown): unknown {
  if (body === undefined || body === null) return undefined;
  if (type === RequestBodyType.FORM_DATA && typeof body === "object") {
    const form = new FormData();
    Object.entries(body as Record<string, unknown>).forEach(([key, value]) => {
      if (value !== undefined && value !== null) form.append(key, value instanceof Blob ? value : String(value));
    });
    return form;
  }
  if (type === RequestBodyType.QUERY_STRING && typeof body === "object") {
    return new URLSearchParams(Object.entries(body as Record<string, unknown>).map(([k, v]) => [k, String(v)]));
  }
  return body;
}
