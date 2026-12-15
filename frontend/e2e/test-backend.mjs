// A stand-in for Spring Boot, so the proxy test needs no Java, database or Keycloak.
import { createServer } from 'node:http'

const port = Number(process.env.TEST_BACKEND_PORT ?? 18091)

createServer((request, response) => {
  const url = new URL(request.url ?? '/', 'http://localhost')
  response.setHeader('X-Test-Backend', 'yes')
  if (url.pathname === '/health') return response.end('ok')
  if (url.pathname === '/api/v1/me') {
    response.writeHead(401, { 'Content-Type': 'application/json', 'X-Request-ID': 'test-backend-request' })
    return response.end(JSON.stringify({ code: 'UNAUTHENTICATED', message: 'Sign in first.', requestId: 'test-backend-request' }))
  }
  if (url.pathname === '/oauth2/authorization/keycloak') {
    response.writeHead(302, { Location: 'http://identity-provider.invalid/auth' })
    return response.end()
  }
  if (url.pathname === '/sign-in-error.html') {
    response.writeHead(200, { 'Content-Type': 'text/html' })
    return response.end('<!doctype html><title>Sign-in error</title><h1>Test backend sign-in error</h1>')
  }
  response.writeHead(404, { 'Content-Type': 'application/json' })
  response.end(JSON.stringify({ code: 'NOT_FOUND', message: 'No such path.' }))
}).listen(port)
