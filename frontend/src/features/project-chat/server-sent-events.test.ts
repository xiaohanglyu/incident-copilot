import { describe, expect, it } from 'vitest'
import { EventParser, readServerSentEvents, type ServerSentEvent } from './server-sent-events'

function streamOf(chunks: Uint8Array[]) {
  let cancelled = false
  const stream = new ReadableStream<Uint8Array>({
    pull(controller) {
      const next = chunks.shift()
      if (next) controller.enqueue(next)
      else controller.close()
    },
    cancel() {
      cancelled = true
    },
  })
  return { stream, isCancelled: () => cancelled }
}

async function readAll(chunks: Uint8Array[]): Promise<ServerSentEvent[]> {
  const events: ServerSentEvent[] = []
  for await (const event of readServerSentEvents(streamOf(chunks).stream)) events.push(event)
  return events
}

/** Every byte in its own read. */
function byteByByte(text: string) {
  return Array.from(new TextEncoder().encode(text), (byte) => Uint8Array.of(byte))
}

describe('readServerSentEvents', () => {
  it('joins characters and frames split across reads', async () => {
    const text = 'event: delta\ndata: {"text":"延迟 ✅ é"}\n\nevent:done\ndata:{}\n\n'

    expect(await readAll(byteByByte(text))).toEqual([
      { event: 'delta', data: '{"text":"延迟 ✅ é"}' },
      { event: 'done', data: '{}' },
    ])
  })

  it('accepts CR, LF and CRLF line ends, even with CRLF split across reads', async () => {
    const encoder = new TextEncoder()
    const chunks = [encoder.encode('event: a\r'), encoder.encode('\ndata: 1\r\n\r'), encoder.encode('\nevent: b\rdata: 2\r\r')]

    expect(await readAll(chunks)).toEqual([
      { event: 'a', data: '1' },
      { event: 'b', data: '2' },
    ])
  })

  it('skips comments and other fields, and joins data lines', async () => {
    const text = ': keep-alive\n\nid: 7\nretry: 100\ndata: first\ndata:second\n\n:x\ndata\n\n'

    expect(await readAll(byteByByte(text))).toEqual([
      { event: 'message', data: 'first\nsecond' },
      { event: 'message', data: '' },
    ])
  })

  it('drops an event the stream ends in the middle of', async () => {
    const events = await readAll([new TextEncoder().encode('event: delta\ndata: {"text":"a"}\n\nevent: done\ndata: {}')])

    expect(events).toEqual([{ event: 'delta', data: '{"text":"a"}' }])
  })

  it('cancels the stream when the reader stops early', async () => {
    const source = streamOf([new TextEncoder().encode('data: 1\n\n'), new TextEncoder().encode('data: 2\n\n')])

    for await (const event of readServerSentEvents(source.stream)) {
      expect(event.data).toBe('1')
      break
    }

    expect(source.isCancelled()).toBe(true)
  })
})

describe('EventParser', () => {
  it('keeps a lone CR until it knows whether LF follows', () => {
    const parser = new EventParser()

    expect(parser.push('data: x\r')).toEqual([])
    expect(parser.push('\r')).toEqual([])
    expect(parser.push('\n')).toEqual([{ event: 'message', data: 'x' }])
  })
})
