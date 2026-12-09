import type { FieldPath, FieldValues, UseFormSetError } from "react-hook-form";
import { isHttpException } from "@/lib/api-request";

/**
 * Puts the API's per-field validation errors (400 VALIDATION_FAILED, `errors[]`) under the matching inputs.
 * Field names from the API may be nested ("admin.email"); they match react-hook-form paths when the form mirrors
 * the request body; `prefix` is stripped first, for a form that mirrors a nested part ("application.").
 * Returns true if any error was placed.
 */
export function applyFieldErrors<T extends FieldValues>(error: unknown, setError: UseFormSetError<T>, known: readonly string[], prefix = ""): boolean {
  if (!isHttpException(error)) return false;
  let placed = false;
  for (const fieldError of error.fieldErrors) {
    const field = prefix && fieldError.field.startsWith(prefix) ? fieldError.field.slice(prefix.length) : fieldError.field;
    if (known.includes(field)) {
      setError(field as FieldPath<T>, { type: "server", message: fieldError.message });
      placed = true;
    }
  }
  return placed;
}
