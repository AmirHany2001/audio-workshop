import type { FieldErrors, FieldValues, UseFormSetError, Path } from 'react-hook-form'
import type { TFunction } from 'i18next'
import { ApiError } from '../api/ApiError'

/**
 * Two kinds of message end up on a field. A rule from the form's own schema carries a translation key
 * ("validation.email"); a message from the server is already text in the right language (type "server").
 */
export function fieldMessage<T extends FieldValues>(
  errors: FieldErrors<T>,
  name: Path<T>,
  t: TFunction,
  values?: Record<string, unknown>,
): string | undefined {
  const error = errors[name]
  if (!error || typeof error.message !== 'string') return undefined
  if (error.type === 'server') return error.message
  const key: string = error.message
  return String(t(key, values ?? {}))
}

/** Puts the server's field errors on their fields. Returns the fields that were not part of this form. */
export function applyServerFieldErrors<T extends FieldValues>(
  error: ApiError,
  setError: UseFormSetError<T>,
  known: readonly string[],
): string[] {
  const leftovers: string[] = []
  for (const item of error.fieldErrors) {
    if (known.includes(item.field)) {
      setError(item.field as Path<T>, { type: 'server', message: item.message })
    } else {
      leftovers.push(item.message)
    }
  }
  return leftovers
}
