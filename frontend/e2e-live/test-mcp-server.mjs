// A Streamable HTTP MCP server for the live suite, so a connection test runs end to end
// without a hosted server or a real token. It listens on 127.0.0.1 only.
//
// It accepts only the bearer token it was started with, and offers one tool.

import { createServer } from 'node:http'

export function startTestMcpServer(token) {
  const server = createServer(async (request, response) => {
    if (request.method !== 'POST') return respond(response, 405)

    if (request.headers.authorization !== `Bearer ${token}`) return respond(response, 401, { message: 'Unauthorized' })

    const message = JSON.parse(await readBody(request))
    const result = resultOf(message)

    if (!result) return respond(response, 202)
    respond(response, 200, { jsonrpc: '2.0', id: message.id, result })
  })

  return new Promise((resolveStart) => {
    server.listen(0, '127.0.0.1', () => {
      resolveStart({
        url: `http://127.0.0.1:${server.address().port}/mcp`,
        close: () =>
          new Promise((done) => {
            server.close(done)
            server.closeAllConnections()
          }),
      })
    })
  })
}

function resultOf({ method, params }) {
  if (method === 'initialize') {
    return {
      protocolVersion: params.protocolVersion,
      capabilities: { tools: {} },
      serverInfo: { name: 'live-test', version: '1' },
    }
  }

  if (method === 'tools/list') {
    return { tools: [{ name: 'list_commits', description: 'Recent commits', inputSchema: { type: 'object' } }] }
  }
  return null
}

function respond(response, status, body) {
  response.writeHead(status, { 'Content-Type': 'application/json' })
  response.end(body && JSON.stringify(body))
}

async function readBody(request) {
  let body = ''
  for await (const chunk of request) body += chunk
  return body
}
