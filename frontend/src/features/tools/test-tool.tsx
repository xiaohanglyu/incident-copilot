import { useMutation, useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { MAX_PAGE_SIZE } from '@/api/pagination'
import { fetchListPage } from '@/api/queries'
import { toRequestError } from '@/api/request-error'
import { ErrorState, LoadingState } from '@/components/states'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle, DialogTrigger } from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { NativeSelect } from '@/components/ui/native-select'
import { fetchAllPages } from '@/features/access/grants'
import { incidentKeys, incidentList, type IncidentFilters } from '@/features/incidents/incident-api'
import { fetchSessions, investigationKeys } from '@/features/investigation/investigation-api'
import { useProject } from '@/features/projects/use-projects'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { executeTool, type Tool, type ToolScope } from './tool-api'

type Props = { projectId: string; tool: Tool }

export function TestTool({ projectId, tool }: Props) {
  return (
    <Dialog>
      <DialogTrigger asChild>
        <Button className="mt-4">Test Tool</Button>
      </DialogTrigger>
      <DialogContent className="grid-cols-[minmax(0,1fr)]">
        <DialogHeader>
          <DialogTitle>Test {tool.name}</DialogTitle>
          <DialogDescription>Run this tool once without sending a chat message.</DialogDescription>
        </DialogHeader>
        <IncidentPicker projectId={projectId} tool={tool} />
      </DialogContent>
    </Dialog>
  )
}

function IncidentPicker({ projectId, tool }: Props) {
  const me = useCurrentUser()
  const session = useSession()
  const project = useProject(projectId)
  const [incidentId, setIncidentId] = useState('')
  const filters: IncidentFilters = { status: 'INVESTIGATING', investigatorId: me.id }
  const incidents = useQuery({
    queryKey: [...incidentKeys.lists(me.id, projectId), { ...filters, size: MAX_PAGE_SIZE, allPages: true }],
    queryFn: ({ signal }) =>
      fetchAllPages((page) => fetchListPage(session, incidentList(me.id, projectId), { filters, page, size: MAX_PAGE_SIZE }, signal)),
    enabled: project.data?.status === 'ACTIVE',
  })

  if (project.isError) return <ErrorState error={toRequestError(project.error)} onRetry={() => void project.refetch()} />
  if (project.data?.status === 'DISABLED') return <p>Tool testing requires an active project.</p>
  if (incidents.isPending) return <LoadingState label="Loading investigations…" />
  if (incidents.isError) return <ErrorState error={toRequestError(incidents.error)} onRetry={() => void incidents.refetch()} />
  const eligible = incidents.data.filter((item) => item.status === 'INVESTIGATING' && item.investigator.id === me.id)
  if (!eligible.length) return <p>You have no incidents under investigation assigned to you in this project.</p>

  return (
    <>
      <label className="grid gap-1 text-sm font-medium">
        Investigation incident
        <NativeSelect value={incidentId} onChange={(event) => setIncidentId(event.target.value)}>
          <option value="">Select an incident</option>
          {eligible.map((item) => (
            <option key={item.id} value={item.id}>{item.incidentNumber} · {item.title}</option>
          ))}
        </NativeSelect>
      </label>
      {eligible.some((item) => item.id === incidentId) && (
        <SessionPicker key={incidentId} incidentId={incidentId} tool={tool} projectId={projectId} />
      )}
    </>
  )
}

function SessionPicker({ incidentId, tool, projectId }: Props & { incidentId: string }) {
  const session = useSession()
  const me = useCurrentUser()
  const [sessionId, setSessionId] = useState('')
  const sessions = useQuery({
    queryKey: investigationKeys.sessions(me.id, projectId, incidentId),
    queryFn: ({ signal }) => fetchSessions(session, projectId, incidentId, signal),
  })

  if (sessions.isPending) return <LoadingState label="Loading sessions…" />
  if (sessions.isError) return <ErrorState error={toRequestError(sessions.error)} onRetry={() => void sessions.refetch()} />
  if (!sessions.data.length) return <p>This incident has no sessions. Open a chat on the incident before testing.</p>

  return (
    <>
      <label className="grid gap-1 text-sm font-medium">
        Investigation session
        <NativeSelect value={sessionId} onChange={(event) => setSessionId(event.target.value)}>
          <option value="">Select a session</option>
          {sessions.data.map((item) => <option key={item.id} value={item.id}>{item.title}</option>)}
        </NativeSelect>
      </label>
      {sessions.data.some((item) => item.id === sessionId) && (
        <ExecutionForm key={sessionId} scope={{ projectId, incidentId, sessionId }} tool={tool} />
      )}
    </>
  )
}

// Each selection owns its form and mutation observer. Late completions cannot update a new selection.
function ExecutionForm({ scope, tool }: { scope: ToolScope; tool: Tool }) {
  const session = useSession()
  const execution = useMutation({
    mutationFn: (inputs: Record<string, string | number>) => executeTool(session, scope, tool.name, inputs),
    retry: false,
    gcTime: 0,
    onMutate: () => console.debug('Tool test started', { tool: tool.name }),
    onSuccess: ({ executionId, durationMs }) => console.debug('Tool test succeeded', { executionId, durationMs }),
    onError: (failure) => {
      const error = toRequestError(failure)
      console.debug('Tool test failed', { kind: error.kind, requestId: error.requestId })
    },
  })

  return (
    <form className="grid min-w-0 gap-4" onSubmit={(event) => {
      event.preventDefault()
      if (execution.isPending) return
      const form = new FormData(event.currentTarget)
      const inputs: Record<string, string | number> = {}
      for (const field of tool.inputs) {
        const value = form.get(field.name)
        if (typeof value !== 'string' || !value) continue
        inputs[field.name] = field.types.includes('integer') && /^[+-]?\d+$/.test(value) && Number.isSafeInteger(Number(value))
          ? Number(value) : value
      }
      execution.mutate(inputs)
    }}>
      {tool.inputs.map((field) => (
        <label key={field.name} className="grid gap-1 text-sm">
          <span className="font-medium">{field.name} {field.isRequired ? '(required)' : '(optional)'}</span>
          <Input name={field.name} required={field.isRequired} disabled={execution.isPending}
            type={field.types.length === 1 && field.types[0] === 'integer' ? 'number' : 'text'}
            maxLength={field.maxLength} min={field.minimum} max={field.maximum} />
          <span className="text-muted-foreground">{field.description}</span>
        </label>
      ))}
      <Button type="submit" disabled={execution.isPending}>{execution.isPending ? 'Running…' : 'Run tool'}</Button>
      {execution.isError && <ErrorState title="Tool test failed" error={toRequestError(execution.error)} />}
      {execution.isSuccess && (
        <section aria-live="polite" className="grid min-w-0 gap-2">
          <h3 className="text-sm font-semibold">Result · {execution.data.durationMs} ms</h3>
          <pre className="max-h-72 overflow-auto rounded-md bg-muted p-3 text-xs whitespace-pre-wrap [overflow-wrap:anywhere]">
            {JSON.stringify(execution.data.data, null, 2)}
          </pre>
        </section>
      )}
    </form>
  )
}
