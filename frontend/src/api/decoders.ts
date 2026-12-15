import { RequestError } from './request-error'

// Small hand-written checks: a response that breaks the contract becomes an error
// instead of undefined values deep inside a screen.

export type Decoder<T> = (json: unknown) => T

type JsonObject = Record<string, unknown>

export function invalidResponse(detail: string): RequestError {
  return new RequestError('invalid-response', `The server sent an unexpected response (${detail}).`)
}

export function asObject(json: unknown, what: string): JsonObject {
  if (typeof json !== 'object' || json === null || Array.isArray(json)) throw invalidResponse(what)
  return json as JsonObject
}

export function requiredString(object: JsonObject, key: string): string {
  const value = object[key]
  if (typeof value !== 'string' || value === '') throw invalidResponse(key)
  return value
}

export function nullableString(object: JsonObject, key: string): string | null {
  const value = object[key]
  if (value === null || value === undefined) return null
  if (typeof value !== 'string') throw invalidResponse(key)
  return value
}

function nonNegativeInteger(object: JsonObject, key: string): number {
  const value = object[key]
  if (typeof value !== 'number' || !Number.isInteger(value) || value < 0) throw invalidResponse(key)
  return value
}

export type Page<T> = {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

export function pageOf<T>(decodeItem: Decoder<T>): Decoder<Page<T>> {
  return (json) => {
    const object = asObject(json, 'page')
    if (!Array.isArray(object.content)) throw invalidResponse('content')
    return {
      content: object.content.map(decodeItem),
      page: nonNegativeInteger(object, 'page'),
      size: nonNegativeInteger(object, 'size'),
      totalElements: nonNegativeInteger(object, 'totalElements'),
      totalPages: nonNegativeInteger(object, 'totalPages'),
    }
  }
}
