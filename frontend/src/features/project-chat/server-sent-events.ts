/** One event from a `text/event-stream` body. */
export type ServerSentEvent = { event: string; data: string }

const LINE_END = /\r\n|\r|\n/

/**
 * Reads events from a stream of bytes as they complete, in order. Bytes of one character
 * and lines of one event may arrive in different reads. Comments, IDs and retry hints are
 * skipped. An event left unfinished when the stream ends is dropped, as the standard says.
 * Stopping early cancels the stream.
 */
export async function* readServerSentEvents(body: ReadableStream<Uint8Array>): AsyncGenerator<ServerSentEvent> {
  const reader = body.getReader()
  const decoder = new TextDecoder('utf-8')
  const parser = new EventParser()
  let isDone = false

  try {
    while (true) {
      const { value, done } = await reader.read()
      if (done) break
      yield* parser.push(decoder.decode(value, { stream: true }))
    }
    isDone = true
    yield* parser.push(decoder.decode(), true)
  } finally {
    if (!isDone) await reader.cancel().catch(() => {})
    reader.releaseLock()
  }
}

/** Turns text, in pieces of any size, into events. */
export class EventParser {
  private buffer = ''
  private eventName = ''
  private dataLines: string[] = []

  /** The events the text completes. With `isEnd`, a final line without a line break counts too. */
  push(text: string, isEnd = false): ServerSentEvent[] {
    const events: ServerSentEvent[] = []
    this.buffer += text

    while (true) {
      const match = LINE_END.exec(this.buffer)
      if (!match) break
      // A lone CR at the end may be the first half of a CRLF still on its way.
      if (match[0] === '\r' && match.index === this.buffer.length - 1 && !isEnd) break

      const line = this.buffer.slice(0, match.index)
      this.buffer = this.buffer.slice(match.index + match[0].length)
      const event = this.readLine(line)
      if (event) events.push(event)
    }

    if (isEnd && this.buffer !== '') {
      this.readLine(this.buffer)
      this.buffer = ''
    }
    return events
  }

  private readLine(line: string): ServerSentEvent | null {
    if (line === '') return this.dispatch()
    if (line.startsWith(':')) return null

    const colon = line.indexOf(':')
    const field = colon === -1 ? line : line.slice(0, colon)
    let value = colon === -1 ? '' : line.slice(colon + 1)
    if (value.startsWith(' ')) value = value.slice(1)

    if (field === 'event') this.eventName = value
    if (field === 'data') this.dataLines.push(value)
    return null
  }

  private dispatch(): ServerSentEvent | null {
    const event = this.dataLines.length > 0 ? { event: this.eventName || 'message', data: this.dataLines.join('\n') } : null
    this.eventName = ''
    this.dataLines = []
    return event
  }
}
