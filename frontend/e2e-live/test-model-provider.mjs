// An OpenAI-compatible chat endpoint for the live suite, so Project Chat runs end to end
// without a real model or key. It listens on 127.0.0.1 only.
//
// It answers "Echo: <prompt>", streamed word by word when asked to stream. A prompt that
// contains [slow] streams one word every 150 ms for a long time, so a test can act in the
// middle of a reply. GET /requests lists what it received, and whether each answer
// finished or the caller hung up first. GET /v1/models lists the one model it serves, for
// an admin's connection test.
//
// An investigation sends a system prompt that asks for an outcome line before the answer,
// so those replies start with one.

import { createServer } from 'node:http'

const SLOW_MARKER = '[slow]'

export function startTestModelProvider() {
  const requests = []

  const server = createServer(async (request, response) => {
    if (request.method === 'GET' && request.url === '/requests') {
      response.writeHead(200, { 'Content-Type': 'application/json' })
      return response.end(JSON.stringify(requests))
    }
    if (request.method === 'GET' && request.url === '/v1/models') {
      response.writeHead(200, { 'Content-Type': 'application/json' })
      return response.end(JSON.stringify({ object: 'list', data: [{ id: 'live-test-model', object: 'model' }] }))
    }
    if (request.method !== 'POST' || request.url !== '/v1/chat/completions') {
      response.writeHead(404, { 'Content-Type': 'application/json' })
      return response.end(JSON.stringify({ error: { message: 'Not found' } }))
    }

    const body = JSON.parse(await readBody(request))
    const record = {
      model: body.model,
      messages: body.messages,
      stream: body.stream === true,
      maxTokens: body.max_tokens ?? null,
      hasAuthorization: request.headers.authorization !== undefined,
      fields: Object.keys(body).sort(),
      outcome: 'pending',
    }
    requests.push(record)
    response.on('close', () => {
      if (record.outcome === 'pending') record.outcome = 'hung-up'
    })

    const prompt = body.messages?.at(-1)?.content ?? ''
    const isSlow = prompt.includes(SLOW_MARKER)
    const isInvestigation = body.messages?.[0]?.role === 'system'
    const answer = isSlow ? Array.from({ length: 200 }, (_, index) => `word${index} `) : `Echo: ${prompt}`.match(/\S+\s*/g) ?? []
    const words = isInvestigation ? ['OUTCOME: COMPLETED\n', ...answer] : answer

    if (!record.stream) {
      if (isSlow) await pause(30_000, response)
      if (response.destroyed) return
      response.writeHead(200, { 'Content-Type': 'application/json' })
      response.end(JSON.stringify(completion(words.join(''))))
      record.outcome = 'finished'
      return
    }

    response.writeHead(200, { 'Content-Type': 'text/event-stream' })
    for (const word of words) {
      await pause(isSlow ? 150 : 10, response)
      if (response.destroyed) return
      response.write(`data: ${JSON.stringify(chunk({ content: word }, null))}\n\n`)
    }
    response.write(`data: ${JSON.stringify(chunk({}, 'stop'))}\n\n`)
    response.end('data: [DONE]\n\n')
    record.outcome = 'finished'
  })

  return new Promise((resolveStart) => {
    server.listen(0, '127.0.0.1', () => {
      const { port } = server.address()
      resolveStart({
        url: `http://127.0.0.1:${port}`,
        // Streams keep connections open, so close them instead of waiting.
        close: () =>
          new Promise((resolveClose) => {
            server.close(() => resolveClose())
            server.closeAllConnections()
          }),
      })
    })
  })
}

function readBody(request) {
  return new Promise((resolveBody, reject) => {
    const parts = []
    request.on('data', (part) => parts.push(part))
    request.on('end', () => resolveBody(Buffer.concat(parts).toString('utf8')))
    request.on('error', reject)
  })
}

function pause(milliseconds, response) {
  return new Promise((resolvePause) => {
    const finish = () => {
      clearTimeout(timer)
      response.off('close', finish)
      resolvePause()
    }
    const timer = setTimeout(finish, milliseconds)
    response.once('close', finish)
  })
}

function completion(text) {
  return {
    id: 'chatcmpl-live',
    object: 'chat.completion',
    created: 1,
    model: 'live-test-model',
    choices: [{ index: 0, message: { role: 'assistant', content: text }, finish_reason: 'stop', logprobs: null }],
    usage: { prompt_tokens: 1, completion_tokens: 1, total_tokens: 2 },
  }
}

function chunk(delta, finishReason) {
  return {
    id: 'chatcmpl-live',
    object: 'chat.completion.chunk',
    created: 1,
    model: 'live-test-model',
    choices: [{ index: 0, delta, finish_reason: finishReason, logprobs: null }],
  }
}
