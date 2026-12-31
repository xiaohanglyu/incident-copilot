// Runs the live Playwright suite against throwaway services: PostgreSQL, Redis and
// Keycloak from compose.live.yaml, the backend jar, and Vite on port 5173. Every run gets
// fresh credentials, its own Compose project and random ports, and removes all of it at
// the end, also when setup or a test fails. Arguments are passed on to Playwright.
//
//   npm run test:live
//   npm run test:live -- --project=desktop-1280 --headed

import { spawn, spawnSync } from 'node:child_process'
import { randomBytes } from 'node:crypto'
import { closeSync, mkdtempSync, openSync, readdirSync, readFileSync, rmSync } from 'node:fs'
import { createServer } from 'node:net'
import { tmpdir } from 'node:os'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { startTestMcpServer } from './test-mcp-server.mjs'
import { startTestModelProvider } from './test-model-provider.mjs'

const FRONTEND = resolve(dirname(fileURLToPath(import.meta.url)), '..')
const ROOT = resolve(FRONTEND, '..')
const BACKEND = join(ROOT, 'backend')
const COMPOSE_FILE = join(ROOT, 'compose.live.yaml')
const READY_TIMEOUT_MS = 180_000
const FRONTEND_PORT = 5173
// alice's subject in keycloak/incident-copilot-realm.json: she becomes the first admin.
const ALICE_SUBJECT = '3f9a8e2c-1b4d-4c6e-9a7f-0d2e5b8c1a01'
const isCi = process.env.CI === 'true'
// compose.yaml's project name, from the repository folder: its volumes hold the developer's data.
const DEVELOPER_PROJECT = 'incident-copilot'

class SetupError extends Error {}

const secret = () => randomBytes(24).toString('base64url')
const secrets = {
  DB_PASSWORD: secret(),
  REDIS_PASSWORD: secret(),
  KEYCLOAK_ADMIN_PASSWORD: secret(),
  OIDC_CLIENT_SECRET: secret(),
  KEYCLOAK_TEST_USER_PASSWORD: secret(),
  MCP_CREDENTIAL_ENCRYPTION_KEY: randomBytes(32).toString('base64'),
  // A key for a provider that is never contacted: the tests check it is never shown.
  SYNTHETIC_MODEL_KEY: `sk-live-${secret()}`,
  // The only token the test MCP server accepts.
  SYNTHETIC_MCP_TOKEN: secret(),
}
if (process.env.GITHUB_ACTIONS === 'true') {
  // Keeps the values out of the job log, should anything print them.
  for (const value of Object.values(secrets)) console.log(`::add-mask::${value}`)
}

const project = `incident-copilot-live-${Date.now().toString(36)}-${randomBytes(3).toString('hex')}`
const workDir = mkdtempSync(join(tmpdir(), 'incident-copilot-live-'))
let backendProcess = null
let modelProvider = null
let mcpServer = null
let composeStarted = false
let isCleaningUp = false

function log(message) {
  console.log(`[live] ${message}`)
}

function run(command, args, options = {}) {
  const result = spawnSync(command, args, { stdio: 'inherit', ...options })
  if (result.error) throw new SetupError(`${command} could not start: ${result.error.message}`)
  if (result.status !== 0) throw new SetupError(`${command} ${args[0]} failed with exit code ${result.status}.`)
  return result
}

function compose(args, options = {}) {
  return run('docker', ['compose', '--project-name', project, '--file', COMPOSE_FILE, ...args], {
    env: { ...process.env, ...secrets },
    ...options,
  })
}

/**
 * The volumes of the developer's own Compose project, by name and creation time. The
 * live stack keeps its data in tmpfs, so a run must leave these exactly as it found them.
 */
function developerVolumes() {
  const result = spawnSync(
    'docker',
    ['volume', 'ls', '--filter', `label=com.docker.compose.project=${DEVELOPER_PROJECT}`, '--format', '{{.Name}}'],
    { encoding: 'utf8' },
  )
  if (result.status !== 0) return null
  return result.stdout
    .split('\n')
    .filter(Boolean)
    .sort()
    .map((name) => {
      const created = spawnSync('docker', ['volume', 'inspect', '--format', '{{.CreatedAt}}', name], { encoding: 'utf8' })
      return `${name} ${created.stdout.trim()}`
    })
}

function liveVolumes() {
  const result = spawnSync('docker', ['volume', 'ls', '-q', '--filter', `label=com.docker.compose.project=${project}`], {
    encoding: 'utf8',
  })
  return result.status === 0 ? result.stdout.split('\n').filter(Boolean) : []
}

function checkVolumes(before) {
  const after = developerVolumes()
  if (before !== null && after !== null && JSON.stringify(before) !== JSON.stringify(after)) {
    throw new SetupError(`The run changed the developer volumes: before ${before.join(', ')}; after ${after.join(', ')}.`)
  }
  const left = liveVolumes()
  if (left.length > 0) throw new SetupError(`The run left volumes behind: ${left.join(', ')}.`)
}

function requireTools() {
  for (const [command, args] of [
    ['docker', ['compose', 'version']],
    ['java', ['-version']],
    ['mvn', ['-v']],
  ]) {
    const result = spawnSync(command, args, { stdio: 'ignore' })
    if (result.error || result.status !== 0) throw new SetupError(`${command} is required to run the live suite.`)
  }
}

function freePort() {
  return new Promise((resolvePort, reject) => {
    const server = createServer()
    server.once('error', reject)
    server.listen(0, '127.0.0.1', () => {
      const { port } = server.address()
      server.close(() => resolvePort(port))
    })
  })
}

/** Free on both loopback addresses: Vite may listen on ::1 only, as "localhost" resolves there first. */
async function isPortFree(port) {
  for (const host of ['127.0.0.1', '::1']) {
    if (!(await isPortFreeOn(port, host))) return false
  }
  return true
}

function isPortFreeOn(port, host) {
  return new Promise((resolveFree) => {
    const server = createServer()
    server.once('error', (error) => resolveFree(error.code === 'EADDRNOTAVAIL'))
    server.listen(port, host, () => server.close(() => resolveFree(true)))
  })
}

function publishedPort(service, containerPort) {
  const result = compose(['port', service, String(containerPort)], { stdio: ['ignore', 'pipe', 'inherit'] })
  const port = Number(result.stdout.toString().trim().split(':').pop())
  if (!port) throw new SetupError(`Could not find the port of ${service}.`)
  return port
}

async function waitFor(description, check) {
  const deadline = Date.now() + READY_TIMEOUT_MS
  while (Date.now() < deadline) {
    if (await check().catch(() => false)) return
    await new Promise((done) => setTimeout(done, 1_000))
  }
  throw new SetupError(`${description} was not ready within ${READY_TIMEOUT_MS / 1000} seconds.`)
}

function backendJar() {
  const jar = readdirSync(join(BACKEND, 'target')).find((name) => name.endsWith('.jar') && !name.endsWith('-plain.jar'))
  if (!jar) throw new SetupError('mvn package did not produce a jar in backend/target.')
  return join(BACKEND, 'target', jar)
}

async function startBackend(ports) {
  const issuer = `http://localhost:${ports.keycloak}/realms/incident-copilot`
  const output = openSync(join(workDir, 'backend.log'), 'w')
  // The working directory is empty, so the backend does not read a developer's .env.
  backendProcess = spawn('java', ['-jar', backendJar()], {
    cwd: workDir,
    stdio: ['ignore', output, output],
    env: {
      ...process.env,
      SPRING_PROFILES_ACTIVE: 'local',
      SERVER_PORT: String(ports.backend),
      DB_HOST: '127.0.0.1',
      DB_PORT: String(ports.postgres),
      DB_NAME: 'incident_copilot',
      DB_USERNAME: 'incident_copilot',
      DB_PASSWORD: secrets.DB_PASSWORD,
      REDIS_HOST: '127.0.0.1',
      REDIS_PORT: String(ports.redis),
      REDIS_PASSWORD: secrets.REDIS_PASSWORD,
      SESSION_COOKIE_SECURE: 'false',
      OIDC_REGISTRATION_ID: 'keycloak',
      OIDC_CLIENT_ID: 'incident-copilot',
      OIDC_CLIENT_SECRET: secrets.OIDC_CLIENT_SECRET,
      OIDC_ACCESS_TOKEN_AUDIENCE: 'incident-copilot',
      OIDC_ISSUER_URI: issuer,
      OIDC_AUTHORIZATION_URI: `${issuer}/protocol/openid-connect/auth`,
      OIDC_TOKEN_URI: `${issuer}/protocol/openid-connect/token`,
      OIDC_JWK_SET_URI: `${issuer}/protocol/openid-connect/certs`,
      OIDC_USER_INFO_URI: `${issuer}/protocol/openid-connect/userinfo`,
      OIDC_END_SESSION_URI: `${issuer}/protocol/openid-connect/logout`,
      AUTH_POST_LOGIN_URI: '/',
      AUTH_SIGN_IN_ERROR_URI: '/sign-in-error',
      AUTH_POST_LOGOUT_REDIRECT_URI: '{baseUrl}/signed-out',
      BOOTSTRAP_ADMIN_SUBJECT: ALICE_SUBJECT,
      MCP_CREDENTIAL_ENCRYPTION_KEY: secrets.MCP_CREDENTIAL_ENCRYPTION_KEY,
      // Replaces the packaged, empty models.yml list for this run.
      SPRING_APPLICATION_JSON: JSON.stringify({ 'incident-copilot': { ai: { providers: liveModelProviders(modelProvider.url) } } }),
    },
  })
  closeSync(output)
  let exitCode = null
  backendProcess.once('exit', (code) => (exitCode = code))
  await waitFor('The backend', async () => {
    if (exitCode !== null) throw new SetupError(`The backend stopped during startup with exit code ${exitCode}.`)
    const response = await fetch(`http://127.0.0.1:${ports.backend}/actuator/health`)
    return response.ok && (await response.json()).status === 'UP'
  }).catch((error) => {
    if (exitCode !== null) throw new SetupError(`The backend stopped during startup with exit code ${exitCode}.`)
    throw error
  })
}

/**
 * Providers under .invalid never resolve: reading the registry must not contact them.
 * live-test is the local test provider, which Project Chat calls.
 */
function liveModelProviders(testProviderUrl) {
  const model = (id, displayName, contextWindow, maxOutputTokens, extra = {}) => ({
    id,
    name: 'shared-chat',
    'display-name': displayName,
    'context-window': contextWindow,
    'max-output-tokens': maxOutputTokens,
    tokenizer: 'live-tokenizer',
    ...extra,
  })
  return [
    {
      id: 'live-primary',
      name: 'Live Primary',
      type: 'OPENAI_COMPATIBLE',
      'base-url': 'https://primary.models.invalid/v1',
      'api-key': secrets.SYNTHETIC_MODEL_KEY,
      models: [
        model('live-primary-chat', 'Live Primary Chat', 131072, 8192),
        model('live-primary-retired', 'Live Primary Retired', 8192, 8192, { enabled: false }),
      ],
    },
    {
      id: 'live-unkeyed',
      name: 'Live Unkeyed',
      type: 'OPENAI_COMPATIBLE',
      'base-url': 'https://unkeyed.models.invalid/v1',
      'api-key': '',
      models: [model('live-unkeyed-chat', 'Live Unkeyed Chat', 32768, 2048)],
    },
    {
      id: 'live-test',
      name: 'Live Test Provider',
      type: 'OPENAI_COMPATIBLE',
      'base-url': `${testProviderUrl}/v1`,
      models: [model('live-test-chat', 'Live Test Chat', 8192, 1024, { name: 'live-test-model' })],
    },
  ]
}

function runPlaywright(backendPort, resultsFile, modelProviderUrl, mcpServerUrl) {
  return new Promise((resolveRun) => {
    const child = spawn('npx', ['playwright', 'test', '--config', 'playwright.live.config.ts', ...process.argv.slice(2)], {
      cwd: FRONTEND,
      stdio: 'inherit',
      env: {
        ...process.env,
        LIVE_BACKEND_URL: `http://127.0.0.1:${backendPort}`,
        LIVE_RESULTS_FILE: resultsFile,
        KEYCLOAK_TEST_USER_PASSWORD: secrets.KEYCLOAK_TEST_USER_PASSWORD,
        SYNTHETIC_MODEL_KEY: secrets.SYNTHETIC_MODEL_KEY,
        LIVE_MODEL_PROVIDER_URL: modelProviderUrl,
        SYNTHETIC_MCP_TOKEN: secrets.SYNTHETIC_MCP_TOKEN,
        LIVE_MCP_SERVER_URL: mcpServerUrl,
      },
    })
    child.once('exit', (code) => resolveRun(code ?? 1))
  })
}

/** A run passes only if tests ran, none failed and none were skipped. */
function checkResults(exitCode, resultsFile) {
  let stats
  try {
    stats = JSON.parse(readFileSync(resultsFile, 'utf8')).stats
  } catch {
    throw new SetupError('Playwright wrote no results.')
  }
  log(`${stats.expected} passed, ${stats.unexpected} failed, ${stats.flaky} flaky, ${stats.skipped} skipped.`)
  if (exitCode !== 0 || stats.unexpected > 0) throw new SetupError('Live tests failed.')
  if (stats.skipped > 0) throw new SetupError('Live tests were skipped. Every live scenario must run.')
  if (stats.expected + stats.flaky === 0) throw new SetupError('No live tests ran.')
}

async function stopBackend() {
  if (!backendProcess || backendProcess.exitCode !== null) return
  const stopped = new Promise((done) => backendProcess.once('exit', done))
  backendProcess.kill('SIGTERM')
  const timer = setTimeout(() => backendProcess.kill('SIGKILL'), 15_000)
  await stopped
  clearTimeout(timer)
}

async function cleanUp(hasFailed) {
  if (isCleaningUp) return
  isCleaningUp = true
  await stopBackend()
  await modelProvider?.close()
  await mcpServer?.close()
  if (composeStarted) {
    log(`Removing Compose project ${project}.`)
    spawnSync('docker', ['compose', '--project-name', project, '--file', COMPOSE_FILE, 'down', '--volumes', '--remove-orphans', '--timeout', '5'], {
      stdio: 'inherit',
      env: { ...process.env, ...secrets },
    })
  }
  if (hasFailed && !isCi) {
    log(`Backend log kept in ${join(workDir, 'backend.log')}. Delete the folder when done.`)
  } else {
    rmSync(workDir, { recursive: true, force: true })
  }
}

for (const signal of ['SIGINT', 'SIGTERM']) {
  process.on(signal, async () => {
    log(`${signal} received, cleaning up.`)
    await cleanUp(true)
    process.exit(130)
  })
}

async function main() {
  requireTools()
  if (!(await isPortFree(FRONTEND_PORT))) {
    throw new SetupError(`Port ${FRONTEND_PORT} is in use. Stop the Vite development server first: sign-in returns there.`)
  }

  log('Building the backend.')
  run('mvn', ['-B', '-q', '-f', join(BACKEND, 'pom.xml'), '-DskipTests', 'package'])

  log(`Starting PostgreSQL, Redis and Keycloak as Compose project ${project}.`)
  composeStarted = true
  compose(['up', '--detach', '--wait', '--wait-timeout', String(READY_TIMEOUT_MS / 1000)])
  const ports = {
    postgres: publishedPort('postgres', 5432),
    redis: publishedPort('redis', 6379),
    keycloak: publishedPort('keycloak', 8080),
    backend: await freePort(),
  }

  log('Waiting for the imported realm.')
  await waitFor('The Keycloak realm', async () => {
    const response = await fetch(`http://localhost:${ports.keycloak}/realms/incident-copilot/.well-known/openid-configuration`)
    return response.ok
  })

  log('Starting the test model provider.')
  modelProvider = await startTestModelProvider()

  log('Starting the test MCP server.')
  mcpServer = await startTestMcpServer(secrets.SYNTHETIC_MCP_TOKEN)

  log('Starting the backend.')
  await startBackend(ports)

  const resultsFile = join(workDir, 'results.json')
  const exitCode = await runPlaywright(ports.backend, resultsFile, modelProvider.url, mcpServer.url)
  checkResults(exitCode, resultsFile)
}

let hasFailed = false
const volumesBefore = developerVolumes()
try {
  await main()
} catch (error) {
  hasFailed = true
  log(error instanceof SetupError ? error.message : `Unexpected error: ${error?.message ?? error}`)
} finally {
  await cleanUp(hasFailed)
}
try {
  checkVolumes(volumesBefore)
} catch (error) {
  hasFailed = true
  log(error.message)
}
process.exit(hasFailed ? 1 : 0)
