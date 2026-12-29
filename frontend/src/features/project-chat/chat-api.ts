import type { Requester } from '@/api/api-client'
import { asObject, invalidResponse, pageOf, requiredString, type Decoder } from '@/api/decoders'
import { MAX_PAGE_SIZE } from '@/api/pagination'
import { RequestError, toRequestError } from '@/api/request-error'
import { fetchAllPages } from '@/features/access/grants'
import { projectKeys, projectPath } from '@/features/projects/project-api'
import type { Session } from '@/features/session/session'
import { logDebug, logError } from '@/lib/logger'
import { readServerSentEvents } from './server-sent-events'

/** A model a project member can chat with. */
export type ChatModel = { id: string; displayName: string }

/** What a Send submits: one model and one prompt, nothing else. */
export type ChatMessage = { modelId: string; prompt: string }

export const decodeChatModel: Decoder<ChatModel> = (json) => {
  const object = asObject(json, 'model')
  return { id: requiredString(object, 'id'), displayName: requiredString(object, 'displayName') }
}

/** The reply text. It may be empty, unlike most strings the API returns. */
function decodeText(json: unknown, what: string): string {
  const { text } = asObject(json, what)
  if (typeof text !== 'string') throw invalidResponse('text')
  return text
}

export const chatKeys = {
  /** Under the project's key, so switching projects drops it. */
  models: (me: string, projectId: string) => [...projectKeys.project(me, projectId), 'chat-models'] as const,
}

const MESSAGES = (projectId: string) => `${projectPath(projectId)}/chat/messages`

/** Every page of the project's callable models, by ID. */
export function fetchChatModels(requester: Requester, projectId: string, signal?: AbortSignal): Promise<ChatModel[]> {
  return fetchAllPages((page) =>
    requester.request(`${projectPath(projectId)}/models?page=${page}&size=${MAX_PAGE_SIZE}`, {
      signal,
      decode: pageOf(decodeChatModel),
    }),
  )
}

/** The name to show for each model: its display name, plus its ID when another model shares it. */
export function modelLabels(models: ChatModel[]): Map<string, string> {
  const counts = new Map<string, number>()
  for (const model of models) counts.set(model.displayName, (counts.get(model.displayName) ?? 0) + 1)
  return new Map(
    models.map((model) => [
      model.id,
      (counts.get(model.displayName) ?? 0) > 1 ? `${model.displayName} (${model.id})` : model.displayName,
    ]),
  )
}

/** Sends the prompt and waits for the whole reply. */
export function requestReply(session: Session, projectId: string, message: ChatMessage, signal: AbortSignal) {
  return session.request(MESSAGES(projectId), {
    method: 'POST',
    body: message,
    signal,
    decode: (json) => decodeText(json, 'reply'),
  })
}

/**
 * Sends the prompt and passes each piece of the reply to `onText` as it arrives. Resolves
 * on `done`. Rejects with the server's error on `error`, as cancelled when the signal
 * aborts, and as interrupted when the stream ends without either.
 */
export async function streamReply(
  session: Session,
  projectId: string,
  message: ChatMessage,
  signal: AbortSignal,
  onText: (text: string) => void,
): Promise<void> {
  const response = await session.open(MESSAGES(projectId), { method: 'POST', body: message, signal, accept: 'text/event-stream' })
  await readStreamedReply(response, signal, onText)
}

/**
 * Reads a reply stream: passes each `delta` to `onText`, resolves on `done`, and rejects
 * with the server's error on `error`, as cancelled when the signal aborts, and as
 * interrupted when the stream ends without either. Project Chat and investigation chat
 * share this format. Logs one outcome for the reply, never its text or single events.
 */
export async function readStreamedReply(
  response: Response,
  signal: AbortSignal,
  onText: (text: string) => void,
): Promise<void> {
  const requestId = response.headers.get('X-Request-ID') ?? undefined
  try {
    await readReplyEvents(response, signal, onText)
    logDebug('reply.completed', { requestId })
  } catch (error) {
    const failure = toRequestError(error)
    if (failure.kind === 'cancelled') logDebug('reply.cancelled', { requestId })
    else if (failure.kind === 'network') logDebug('reply.interrupted', { requestId })
    else {
      const fields = { requestId: failure.requestId ?? requestId, errorKind: failure.kind, errorCode: failure.apiError?.code }
      // A broken stream is unexpected; an error the server reports is an outcome.
      if (failure.kind === 'invalid-response') logError('reply.failed', fields)
      else logDebug('reply.failed', fields)
    }
    throw error
  }
}

async function readReplyEvents(response: Response, signal: AbortSignal, onText: (text: string) => void): Promise<void> {
  if (!response.body || !response.headers.get('Content-Type')?.startsWith('text/event-stream')) {
    throw invalidResponse('not an event stream')
  }

  try {
    for await (const { event, data } of readServerSentEvents(response.body)) {
      if (event === 'delta') onText(decodeText(parseJson(data), 'delta'))
      if (event === 'done') return
      if (event === 'error') throw streamError(parseJson(data))
    }
  } catch (error) {
    if (signal.aborted) throw new RequestError('cancelled', 'The request was cancelled.')
    if (error instanceof RequestError) throw error
    throw interrupted()
  }

  if (signal.aborted) throw new RequestError('cancelled', 'The request was cancelled.')
  throw interrupted()
}

function interrupted() {
  return new RequestError('network', 'The reply stopped before it finished. Check your connection and send again.')
}

function parseJson(data: string): unknown {
  try {
    return JSON.parse(data)
  } catch {
    throw invalidResponse('event data')
  }
}

/** The terminal `error` event carries the same body an error response would. */
function streamError(json: unknown): RequestError {
  const object = asObject(json, 'error')
  const code = requiredString(object, 'code')
  const message = requiredString(object, 'message')
  const requestId = typeof object.requestId === 'string' ? object.requestId : undefined
  return new RequestError('http', message, { requestId, apiError: { code, message, requestId, fieldErrors: [] } })
}
