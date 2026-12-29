import { useCallback, useEffect, useRef, useState } from 'react'
import { toRequestError, type RequestError } from '@/api/request-error'
import { useSession } from '@/features/session/session-context'
import { logDebug } from '@/lib/logger'
import { requestReply, streamReply, type ChatMessage } from './chat-api'

export type ChatReply =
  | { status: 'pending'; text: string }
  | { status: 'complete'; text: string }
  /** The user pressed Stop. */
  | { status: 'stopped'; text: string }
  | { status: 'failed'; text: string; error: RequestError }

/**
 * The reply to the latest Send. A new Send replaces it, Stop aborts it, and leaving the
 * page aborts it too. Each Send has a number; anything that arrives for an older one is
 * ignored, so a late piece of a stopped reply never shows up in the next. Nothing is
 * retried: after any outcome, only a new Send asks again.
 */
export function useChatReply(projectId: string) {
  const session = useSession()
  const [reply, setReply] = useState<ChatReply | null>(null)
  const current = useRef<{ number: number; controller: AbortController | null }>({ number: 0, controller: null })

  const abort = useCallback(() => {
    current.current.controller?.abort()
    current.current = { number: current.current.number + 1, controller: null }
  }, [])

  useEffect(() => abort, [abort])

  const send = useCallback(
    async (message: ChatMessage, isStreaming: boolean) => {
      logDebug('user.action', { action: 'send-message', projectId, streaming: isStreaming })
      abort()
      const controller = new AbortController()
      const number = current.current.number
      current.current = { number, controller }
      const isCurrent = () => current.current.number === number
      setReply({ status: 'pending', text: '' })

      try {
        if (isStreaming) {
          await streamReply(session, projectId, message, controller.signal, (text) => {
            if (isCurrent()) setReply((previous) => previous && { ...previous, text: previous.text + text })
          })
          if (isCurrent()) setReply((previous) => ({ status: 'complete', text: previous?.text ?? '' }))
        } else {
          const text = await requestReply(session, projectId, message, controller.signal)
          if (isCurrent()) setReply({ status: 'complete', text })
        }
      } catch (error) {
        if (!isCurrent()) return
        const requestError = toRequestError(error)
        setReply((previous) => ({ status: 'failed', text: previous?.text ?? '', error: requestError }))
      } finally {
        if (isCurrent()) current.current = { number, controller: null }
      }
    },
    [abort, projectId, session],
  )

  const stop = useCallback(() => {
    if (!current.current.controller) return
    logDebug('user.action', { action: 'stop-reply', projectId })
    abort()
    setReply((previous) => previous && { status: 'stopped', text: previous.text })
  }, [abort, projectId])

  return { reply, send, stop }
}
