// @vitest-environment node

import { startTestModelProvider } from './test-model-provider.mjs'

describe('test model provider', () => {
  let provider

  beforeEach(async () => {
    provider = await startTestModelProvider()
  })

  afterEach(() => provider.close())

  function streamReply(prompt, signal) {
    return fetch(`${provider.url}/v1/chat/completions`, {
      method: 'POST',
      signal,
      body: JSON.stringify({ stream: true, messages: [{ role: 'user', content: prompt }] }),
    })
  }

  async function lastOutcome() {
    const response = await fetch(`${provider.url}/requests`)
    return (await response.json()).at(-1)?.outcome
  }

  it('streams a long reply without a listener warning', async () => {
    const warnings = []
    const recordWarning = (warning) => warnings.push(warning.name)
    process.on('warning', recordWarning)

    try {
      const prompt = Array.from({ length: 20 }, (_, index) => `item${index}`).join(' ')
      const response = await streamReply(prompt)
      const reply = await response.text()

      expect(reply).toContain('item19')
      expect(reply).toContain('data: [DONE]')
      expect(await lastOutcome()).toBe('finished')
      expect(warnings).not.toContain('MaxListenersExceededWarning')
    } finally {
      process.off('warning', recordWarning)
    }
  })

  it('starts an investigation reply with its outcome line', async () => {
    const response = await fetch(`${provider.url}/v1/chat/completions`, {
      method: 'POST',
      body: JSON.stringify({
        messages: [
          { role: 'system', content: 'Investigate.' },
          { role: 'user', content: 'hello' },
        ],
      }),
    })

    expect((await response.json()).choices[0].message.content).toBe('OUTCOME: COMPLETED\nEcho: hello')
  })

  it('records a hang-up when the caller disconnects during a slow reply', async () => {
    const caller = new AbortController()
    const response = await streamReply('[slow] hello', caller.signal)
    const reader = response.body.getReader()
    const firstPart = await reader.read()

    expect(new TextDecoder().decode(firstPart.value)).toContain('word0')
    expect(await lastOutcome()).toBe('pending')

    caller.abort()
    await reader.closed.catch(() => {})

    await vi.waitFor(async () => expect(await lastOutcome()).toBe('hung-up'))
  })
})
