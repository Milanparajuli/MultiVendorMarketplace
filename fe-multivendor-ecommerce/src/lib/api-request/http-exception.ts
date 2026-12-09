/** Every failed API call becomes one of these: a business error (status false), an HTTP failure or no connection. */
export class HttpException extends Error {
  readonly status: number;
  /** The backend's stable code, e.g. "FEATURE_NOT_IN_PLAN"; "NO_CONNECTION" when the server was not reached. */
  readonly code: string;
  readonly fieldErrors: ApiFieldError[];
  readonly traceId: string | null;
  readonly noConnection: boolean;

  constructor(init: { status: number; code: string; message: string; fieldErrors?: ApiFieldError[] | null; traceId?: string | null; noConnection?: boolean }) {
    super(init.message);
    this.name = "HttpException";
    this.status = init.status;
    this.code = init.code;
    this.fieldErrors = init.fieldErrors ?? [];
    this.traceId = init.traceId ?? null;
    this.noConnection = init.noConnection ?? false;
  }

  static noConnection(): HttpException {
    return new HttpException({ status: 0, code: "NO_CONNECTION", message: "No connection. Check your internet and try again.", noConnection: true });
  }
}

export function isHttpException(error: unknown): error is HttpException {
  return error instanceof HttpException;
}
