import type { Primitive } from "type-fest";
import type { ApiDetailType, RequestDataType } from "./api-types";
import { RequestMethod } from "./api-types";
import { buildBody, buildHeaders, buildUrl, getCacheOptions, sanitizeApiController } from "./api-schema";

export interface IInitApiRequest {
  apiDetails: ApiDetailType;
  pathVariables?: GenericObj<Primitive>;
  params?: Record<string, Primitive | Primitive[]>;
  requestData?: RequestDataType;
  signal?: AbortSignal;
  headers?: HeadersInit;
}

export default async function initApiRequest<T>(
  input: IInitApiRequest,
): Promise<BackendSuccessResponse<T>> {
  const details = sanitizeApiController(input.apiDetails, input.pathVariables);
  const response = await fetch(buildUrl(details, input.params), {
    method: details.requestMethod ?? RequestMethod.GET,
    headers: await buildHeaders(details, input.headers),
    body: buildBody(details, input.requestData),
    signal: input.signal,
    ...getCacheOptions(details),
  });
  const payload = (await response.json()) as BackendSuccessResponse<T> | BackendErrorResponse<unknown>;
  if (!response.ok || payload.status === false) {
    throw new Error(payload.message || response.statusText);
  }
  return payload as BackendSuccessResponse<T>;
}
