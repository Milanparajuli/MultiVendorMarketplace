export const RequestMethod = {
  GET: "GET",
  POST: "POST",
  PUT: "PUT",
  PATCH: "PATCH",
  DELETE: "DELETE",
} as const;
export type RequestMethod = (typeof RequestMethod)[keyof typeof RequestMethod];

export const RequestBodyType = {
  JSON: "JSON",
  FORM_DATA: "FORM_DATA",
  QUERY_STRING: "QUERY_STRING",
} as const;
export type RequestBodyType = (typeof RequestBodyType)[keyof typeof RequestBodyType];

/**
 * One endpoint. `controllerName` is the path after /api/v1, with `{name}` placeholders for path parameters,
 * e.g. "/platform/tenants/{id}". `actionName` doubles as the react-query key.
 */
export interface ApiDetail {
  controllerName: string;
  actionName: string;
  requestMethod: RequestMethod;
  requestBodyType?: RequestBodyType;
}

export type QueryValue = string | number | boolean | null | undefined;
export type QueryParams = Record<string, QueryValue | readonly QueryValue[]>;
