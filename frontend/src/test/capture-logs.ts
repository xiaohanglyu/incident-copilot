import { onTestFinished, vi } from 'vitest'
import type { LogFields } from '@/lib/logger'

export type LogEntry = { level: 'debug' | 'error'; event: string; fields: LogFields }

/**
 * Records what the app logs from now until the test ends, without printing it.
 * `text` is everything logged, for checking that private values never appear.
 */
export function captureLogs() {
  const entries: LogEntry[] = []
  const record = (level: LogEntry['level']) => (event: unknown, fields: unknown) =>
    entries.push({ level, event: String(event), fields: (fields ?? {}) as LogFields })
  const debug = vi.spyOn(console, 'debug').mockImplementation(record('debug'))
  const error = vi.spyOn(console, 'error').mockImplementation(record('error'))
  onTestFinished(() => {
    debug.mockRestore()
    error.mockRestore()
  })

  return {
    entries,
    events: (prefix = '') => entries.filter((entry) => entry.event.startsWith(prefix)).map((entry) => entry.event),
    find: (event: string, fields: LogFields = {}) =>
      entries.filter((entry) => entry.event === event && Object.entries(fields).every(([key, value]) => entry.fields[key] === value)),
    text: () => JSON.stringify(entries),
  }
}
