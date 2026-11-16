export interface RequestDataType {
  [key: string]: unknown;
}

export enum RequestMethod {
  GET = "GET",
  POST = "POST",
  PUT = "PUT",
  PATCH = "PATCH",
  DELETE = "DELETE",
  HEAD = "HEAD",
}

export enum RequestBodyType {
  JSON = "JSON",
  NO_AUTH = "NO_AUTH",
}

export interface ApiDetailType {
  actionName?: string | string[];
  controllerName: string;
  requestMethod?: RequestMethod;
  requestBodyType?: RequestBodyType;
  baseUrl?: string;
  revalidate?: number | false;
  tags?: string[];
}
