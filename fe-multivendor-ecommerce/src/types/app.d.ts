/** The backend's one response shape (server/README.md → Frontend integration). Global: no import needed. */

interface ApiFieldError {
  field: string;
  code?: string;
  message: string;
}

interface BackendSuccessResponse<T> {
  status: true;
  code: string;
  message: string;
  data: T;
  errors: null;
  timestamp: string;
  traceId: string;
}

interface BackendErrorResponse {
  status: false;
  code: string;
  message: string;
  data: null;
  errors: ApiFieldError[] | null;
  timestamp: string;
  traceId: string;
}

/** Numbered pages (`page` from 0). */
interface PaginatedResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  first: boolean;
  last: boolean;
}

/** Endless lists: pass `nextCursor` back as `cursor` while `hasMore`. */
interface CursorPage<T> {
  content: T[];
  nextCursor: string | null;
  hasMore: boolean;
}
