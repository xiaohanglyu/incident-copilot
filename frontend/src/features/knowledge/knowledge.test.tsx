import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { Grants } from '@/features/access/grants'
import { captureLogs } from '@/test/capture-logs'
import { renderApp } from '@/test/render-app'
import { alice, apiError, deferred, json, page, testBackend, type TestRequest } from '@/test/test-backend'

const PROJECT = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
const OPERATIONS = 'base-operations'
const ARCHIVE = 'base-archive'
const DOCUMENT = 'document-failover'
const project = { id: PROJECT, name: 'Commerce', description: null, status: 'ACTIVE', createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z' }
const api = `/api/v1/projects/${PROJECT}`
const knowledge = `/projects/${PROJECT}/knowledge`
const documentPage = `${knowledge}/documents/${DOCUMENT}`
const editPage = `${documentPage}/edit`
const MANAGER = ['VIEW_PROJECT', 'VIEW_DOCUMENTS', 'MANAGE_DOCUMENTS']
const READER = ['VIEW_PROJECT', 'VIEW_DOCUMENTS']

function grantsFor(permissions: string[]): Grants {
  return {
    roles: [{ role: 'PROJECT_OWNER', projectId: PROJECT }],
    permissions: permissions.map((permission) => ({ permission, scope: 'PROJECT', projectId: PROJECT })),
  }
}

const base = (id: string, name: string, overrides = {}) => ({
  id,
  name,
  description: null as string | null,
  enabled: true,
  documentCount: 0,
  revision: 1,
  ...overrides,
})

type Handlers = NonNullable<NonNullable<Parameters<typeof testBackend>[0]>['handlers']>

type Version = {
  id: string
  versionNumber: number
  title: string
  description: string | null
  type: string
  tags: string[]
  body: string
  publishedBy: { id: string; displayName: string }
  publishedAt: string
}

const version = (versionNumber: number, overrides: Partial<Version> = {}): Version => ({
  id: `version-${versionNumber}`,
  versionNumber,
  title: 'Failover',
  description: null,
  type: 'RUNBOOK',
  tags: ['database'],
  body: `# Published ${versionNumber}`,
  publishedBy: { id: alice.id, displayName: 'Alice Chen' },
  publishedAt: `2026-12-${10 + versionNumber}T08:30:00Z`,
  ...overrides,
})

/** Two bases and one document that change as a backend would, recording every write. */
function knowledgeBackend({ isEmpty = false, handlers = {} as Handlers, permissions = MANAGER } = {}) {
  const state = {
    bases: isEmpty ? [] : [base(ARCHIVE, 'Archive', { enabled: false }), base(OPERATIONS, 'Operations', { documentCount: 1 })],
    document: { id: DOCUMENT, knowledgeBaseId: OPERATIONS, enabled: true, revision: 1 },
    draft: {
      documentId: DOCUMENT,
      title: 'Failover',
      description: null as string | null,
      type: 'RUNBOOK',
      tags: ['database'],
      body: '# Steps',
      revision: 1,
      updatedBy: { id: alice.id, displayName: 'Alice Chen' },
      updatedAt: '2026-12-16T08:30:00Z',
    },
    hasDraft: true,
    versions: [] as Version[],
    isDeleted: false,
  }
  const writes: TestRequest[] = []
  const documentView = () => {
    const current = state.versions.at(-1)
    const { title, description, type, tags, body } = current ?? state.draft
    return {
      ...state.document,
      status: current ? 'PUBLISHED' : 'DRAFT',
      currentVersionId: current?.id ?? null,
      versionNumber: current?.versionNumber ?? null,
      hasDraft: permissions.includes('MANAGE_DOCUMENTS') ? state.hasDraft : null,
      title,
      description,
      type,
      tags,
      body,
      updatedBy: current?.publishedBy ?? state.draft.updatedBy,
      updatedAt: current?.publishedAt ?? state.draft.updatedAt,
    }
  }
  const versionsPath = `${api}/documents/${DOCUMENT}/versions`
  const addVersion = (content: Partial<Version>) => {
    const number = state.versions.length + 1
    const added = version(number, { ...content, id: `version-${number}`, versionNumber: number })
    state.versions.push(added)
    state.document.revision += 1
    return json(added, 201)
  }
  const backend = testBackend({
    grants: grantsFor(permissions),
    handlers: {
      'GET /api/v1/projects': ({ search }) => page([project], search),
      [`GET ${api}`]: () => json(project),
      [`GET ${api}/knowledge-bases`]: ({ search }) => page(state.bases, search),
      [`POST ${api}/knowledge-bases`]: (request) => {
        writes.push(request)
        const created = base('base-new', (request.body as { name: string }).name)
        state.bases.push(created)
        return json(created, 201)
      },
      [`GET ${api}/knowledge-bases/${OPERATIONS}`]: () => json(state.bases.find(({ id }) => id === OPERATIONS)),
      [`PATCH ${api}/knowledge-bases/${OPERATIONS}`]: (request) => {
        writes.push(request)
        const current = state.bases.find(({ id }) => id === OPERATIONS)!
        const body = request.body as { revision: number }
        if (body.revision !== current.revision) return apiError(409, 'KNOWLEDGE_BASE_REVISION_CONFLICT', 'The knowledge base changed.')
        Object.assign(current, body, { revision: current.revision + 1 })
        return json(current)
      },
      [`DELETE ${api}/knowledge-bases/${OPERATIONS}`]: (request) => {
        writes.push(request)
        state.bases = state.bases.filter(({ id }) => id !== OPERATIONS)
        state.isDeleted = true
        return new Response(null, { status: 204 })
      },
      [`GET ${api}/documents`]: ({ search }) => {
        const baseId = search.get('knowledgeBaseId')
        const isShown = !isEmpty && !state.isDeleted && (!baseId || baseId === state.document.knowledgeBaseId)
        return page(isShown ? [documentView()] : [], search)
      },
      [`POST ${api}/documents`]: (request) => {
        writes.push(request)
        const { knowledgeBaseId, ...content } = request.body as typeof state.draft & { knowledgeBaseId: string }
        state.document.knowledgeBaseId = knowledgeBaseId
        Object.assign(state.draft, content)
        return json(documentView(), 201)
      },
      [`GET ${api}/documents/${DOCUMENT}`]: () => (state.isDeleted ? apiError(404, 'DOCUMENT_NOT_FOUND') : json(documentView())),
      [`PATCH ${api}/documents/${DOCUMENT}`]: (request) => {
        writes.push(request)
        const body = request.body as { revision: number }
        if (body.revision !== state.document.revision) return apiError(409, 'DOCUMENT_REVISION_CONFLICT', 'The document changed.')
        Object.assign(state.document, body, { revision: state.document.revision + 1 })
        return json(documentView())
      },
      [`DELETE ${api}/documents/${DOCUMENT}`]: (request) => {
        writes.push(request)
        state.isDeleted = true
        return new Response(null, { status: 204 })
      },
      [`GET ${api}/documents/${DOCUMENT}/draft`]: () => (state.isDeleted ? apiError(404, 'DOCUMENT_NOT_FOUND') : json(state.draft)),
      [`PUT ${api}/documents/${DOCUMENT}/draft`]: (request) => {
        writes.push(request)
        const body = request.body as { revision: number }
        if (body.revision !== state.draft.revision) return apiError(409, 'DOCUMENT_DRAFT_REVISION_CONFLICT', 'Someone else saved this draft.')
        Object.assign(state.draft, body, { revision: state.draft.revision + 1 })
        state.hasDraft = true
        return json(state.draft)
      },
      [`GET ${versionsPath}`]: ({ search }) => page([...state.versions].reverse(), search),
      [`GET ${versionsPath}/version-1`]: () => json(state.versions[0]),
      [`GET ${versionsPath}/version-2`]: () => json(state.versions[1]),
      [`POST ${versionsPath}`]: (request) => {
        writes.push(request)
        const body = request.body as { revision: number }

        if (!state.hasDraft || body.revision !== state.draft.revision) {
          return apiError(409, 'DOCUMENT_DRAFT_REVISION_CONFLICT', 'Someone else saved this draft.')
        }
        state.hasDraft = false
        const { title, description, type, tags, body: text } = state.draft
        return addVersion({ title, description, type, tags, body: text })
      },
      [`POST ${versionsPath}/version-1/rollback`]: (request) => {
        writes.push(request)
        const body = request.body as { revision: number }

        if (body.revision !== state.document.revision) return apiError(409, 'DOCUMENT_REVISION_CONFLICT', 'The document changed.')
        return addVersion(state.versions[0]!)
      },
      ...handlers,
    },
  })
  return { ...backend, state, writes }
}

describe('Knowledge page', () => {
  it('starts empty and opens the base the owner creates', async () => {
    const actor = userEvent.setup()
    const backend = knowledgeBackend({ isEmpty: true })
    await renderApp(knowledge, backend)

    expect(await screen.findByText('No knowledge bases yet')).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'New Document' })).not.toBeInTheDocument()
    await actor.click(screen.getByRole('button', { name: 'New Knowledge Base' }))
    await actor.click(screen.getByRole('button', { name: 'Save' }))
    expect(screen.getByLabelText('Name')).toHaveAccessibleDescription('Enter a name.')
    expect(backend.writes).toHaveLength(0)
    await actor.type(screen.getByLabelText('Name'), ' Guides ')
    await actor.click(screen.getByRole('button', { name: 'Save' }))

    expect(await screen.findByRole('heading', { name: 'Guides' })).toBeInTheDocument()
    expect(backend.writes[0]!.body).toEqual({ name: 'Guides', description: null, enabled: true })
  })

  it('lists all documents, or those of the chosen base', async () => {
    const actor = userEvent.setup()
    const { router } = await renderApp(knowledge, knowledgeBackend())

    const row = (await screen.findByRole('link', { name: 'Failover' })).closest('li')!
    expect(row).toHaveTextContent('Runbook · Operations')
    await actor.click(screen.getByRole('link', { name: /^Archive/ }))

    expect(await screen.findByText('No documents yet')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Archive' }).closest('header')).toHaveTextContent('AI Retrieval off')
    expect(router.state.location.search).toBe(`?knowledgeBaseId=${ARCHIVE}`)
    expect(screen.getByRole('link', { name: 'New Document' })).toHaveAttribute(
      'href',
      `${knowledge}/documents/new?knowledgeBaseId=${ARCHIVE}`,
    )
  })

  it('keeps a stale rename in the form until the owner reloads', async () => {
    const actor = userEvent.setup()
    const backend = knowledgeBackend()
    await renderApp(`${knowledge}?knowledgeBaseId=${OPERATIONS}`, backend)
    await actor.click(await screen.findByRole('button', { name: 'Edit' }))
    Object.assign(backend.state.bases[1]!, { name: 'Runbooks', revision: 2 })

    await actor.clear(screen.getByLabelText('Name'))
    await actor.type(screen.getByLabelText('Name'), 'Mine')
    await actor.click(screen.getByRole('button', { name: 'Save' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('The knowledge base changed.')
    expect(screen.getByLabelText('Name')).toHaveValue('Mine')
    await actor.click(screen.getByRole('button', { name: 'Discard my changes and reload' }))
    await waitFor(() => expect(screen.getByLabelText('Name')).toHaveValue('Runbooks'))
    await actor.click(screen.getByLabelText('AI Retrieval'))
    await actor.click(screen.getByRole('button', { name: 'Save' }))

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(backend.writes[1]!.body).toEqual({ name: 'Runbooks', description: null, enabled: false, revision: 2 })
  })

  it('shows the current number of affected documents before deleting a base', async () => {
    const actor = userEvent.setup()
    const backend = knowledgeBackend()
    await renderApp(`${knowledge}?knowledgeBaseId=${OPERATIONS}`, backend)
    await screen.findByRole('link', { name: 'Failover' })
    backend.state.bases[1]!.documentCount = 3

    await actor.click(screen.getByRole('button', { name: 'Delete' }))
    const dialog = await screen.findByRole('dialog')
    expect(await within(dialog).findByText('3 documents will be deleted.')).toBeInTheDocument()
    expect(backend.writes).toHaveLength(0)
    await actor.click(within(dialog).getByRole('button', { name: 'Delete' }))

    await waitFor(() => expect(screen.queryByRole('heading', { name: 'Operations' })).not.toBeInTheDocument())
    expect(await screen.findByText('No documents yet')).toBeInTheDocument()
  })

  it('does not offer to delete a base whose documents could not be counted', async () => {
    const actor = userEvent.setup()
    await renderApp(
      `${knowledge}?knowledgeBaseId=${OPERATIONS}`,
      knowledgeBackend({ handlers: { [`GET ${api}/knowledge-bases/${OPERATIONS}`]: () => apiError(400, 'INVALID_REQUEST', 'No count') } }),
    )

    await actor.click(await screen.findByRole('button', { name: 'Delete' }))

    const dialog = await screen.findByRole('dialog')
    expect(await within(dialog).findByText('No count')).toBeInTheDocument()
    expect(within(dialog).getByRole('button', { name: 'Delete' })).toBeDisabled()
  })

  it('shows a reader the published documents and nothing to change', async () => {
    const backend = knowledgeBackend({ permissions: READER })
    backend.state.versions.push(version(1))
    await renderApp(`${knowledge}?knowledgeBaseId=${OPERATIONS}`, backend)

    const row = (await screen.findByRole('link', { name: 'Failover' })).closest('li')!
    expect(row).toHaveTextContent('Published v1')
    expect(row).not.toHaveTextContent('Unpublished changes')
    for (const name of ['New Knowledge Base', 'Edit', 'Delete']) {
      expect(screen.queryByRole('button', { name })).not.toBeInTheDocument()
    }
    expect(screen.queryByRole('link', { name: 'New Document' })).not.toBeInTheDocument()
  })

  it('refuses someone who may not read documents without asking for any', async () => {
    const backend = knowledgeBackend({ permissions: ['VIEW_PROJECT', 'VIEW_INCIDENT'] })
    await renderApp(knowledge, backend)

    expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
    expect(backend.calls('GET', `${api}/knowledge-bases`)).toHaveLength(0)
  })
})

describe('New Document page', () => {
  it('previews safely, saves the content in the chosen base and opens it', async () => {
    const logs = captureLogs()
    const actor = userEvent.setup()
    const backend = knowledgeBackend()
    const { router } = await renderApp(`${knowledge}/documents/new?knowledgeBaseId=${OPERATIONS}`, backend)

    await actor.type(await screen.findByLabelText('Title'), 'Rollback')
    await actor.type(screen.getByLabelText('Tags'), 'release{Enter}  {Enter}release{Enter}on, call')
    await actor.click(screen.getByLabelText('Markdown'))
    await actor.paste('## Undo\n\n<script>window.hacked = true</script>\n')
    const preview = screen.getByRole('region', { name: 'Preview' })
    expect(await within(preview).findByRole('heading', { name: 'Undo' })).toBeInTheDocument()
    expect(preview.querySelector('script')).toBeNull()
    expect(preview).toHaveTextContent('<script>window.hacked = true</script>')
    await actor.click(screen.getByRole('button', { name: 'Save draft' }))

    await waitFor(() => expect(router.state.location.pathname).toBe(editPage))
    expect(await screen.findByRole('heading', { name: 'Rollback' })).toBeInTheDocument()
    expect(screen.queryByText('Leave without saving?')).not.toBeInTheDocument()
    expect(backend.writes[0]!.body).toEqual({
      knowledgeBaseId: OPERATIONS,
      title: 'Rollback',
      description: null,
      type: 'GENERAL',
      tags: ['release', 'on, call'],
      body: '## Undo\n\n<script>window.hacked = true</script>\n',
    })
    expect(logs.find('user.action', { action: 'create-document', knowledgeBaseId: OPERATIONS })).toHaveLength(1)
    expect(logs.text()).not.toContain('Rollback')
  })

  it('keeps what was typed when the title is taken', async () => {
    const actor = userEvent.setup()
    await renderApp(
      `${knowledge}/documents/new`,
      knowledgeBackend({ handlers: { [`POST ${api}/documents`]: () => apiError(409, 'DOCUMENT_TITLE_ALREADY_EXISTS', 'The title is taken.') } }),
    )

    await actor.type(await screen.findByLabelText('Title'), 'Failover')
    await actor.click(screen.getByRole('button', { name: 'Save draft' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('The title is taken.')
    expect(screen.getByLabelText('Title')).toHaveValue('Failover')
  })

  it('asks for a knowledge base when the project has none', async () => {
    await renderApp(`${knowledge}/documents/new`, knowledgeBackend({ isEmpty: true }))

    expect(await screen.findByText('Create a knowledge base first')).toBeInTheDocument()
    expect(screen.queryByLabelText('Title')).not.toBeInTheDocument()
  })
})

describe('Published document', () => {
  it('shows a reader the current version and its history without asking for the draft', async () => {
    const actor = userEvent.setup()
    const backend = knowledgeBackend({ permissions: READER })
    backend.state.versions.push(version(1, { title: 'Old failover' }), version(2, { body: '# Now\n\n<script>window.hacked = true</script>' }))
    await renderApp(documentPage, backend)

    const content = await screen.findByRole('article', { name: 'Document content' })
    expect(within(content).getByRole('heading', { name: 'Now' })).toBeInTheDocument()
    expect(content.querySelector('script')).toBeNull()
    expect(content).toHaveTextContent('Published by Alice Chen')
    expect(screen.queryByRole('link', { name: 'Edit' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Delete' })).not.toBeInTheDocument()
    expect(backend.calls('GET', `${api}/documents/${DOCUMENT}/draft`)).toHaveLength(0)
    const history = screen.getByRole('region', { name: 'Version history' })
    expect((await within(history).findByRole('link', { name: 'v2 · Failover' })).closest('li')).toHaveTextContent('Current')

    await actor.click(within(history).getByRole('link', { name: 'v1 · Old failover' }))
    expect(await screen.findByRole('heading', { name: 'Published 1' })).toBeInTheDocument()
    expect(screen.getByText(/Earlier version/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Roll back to this version' })).not.toBeInTheDocument()
  })

  it('opens a document that was never published in its editor', async () => {
    const { router } = await renderApp(documentPage, knowledgeBackend())

    await screen.findByLabelText('Markdown')
    expect(router.state.location.pathname).toBe(editPage)
  })

  it('publishes only saved text and then shows it', async () => {
    const actor = userEvent.setup()
    const backend = knowledgeBackend()
    const { router } = await renderApp(editPage, backend)
    const publish = await screen.findByRole('button', { name: 'Publish' })
    expect(publish).toBeEnabled()

    await actor.type(screen.getByLabelText('Markdown'), ' done')
    expect(publish).toBeDisabled()
    await actor.click(screen.getByRole('button', { name: 'Save draft' }))
    await waitFor(() => expect(publish).toBeEnabled())
    await actor.click(publish)

    await waitFor(() => expect(router.state.location.pathname).toBe(documentPage))
    // The editor's preview has the same heading, so look only in the published content.
    const published = await screen.findByRole('article', { name: 'Document content' })
    expect(within(published).getByRole('heading', { name: 'Steps done' })).toBeInTheDocument()
    expect(screen.getByText(/Published v1/)).toBeInTheDocument()
    expect(backend.writes[1]!.body).toEqual({ revision: 2 })
  })

  it('starts a new draft from the published version only when it is saved', async () => {
    const actor = userEvent.setup()
    const backend = knowledgeBackend()
    backend.state.versions.push(version(1))
    Object.assign(backend.state, { hasDraft: false })
    backend.state.draft.body = '# Published 1'
    await renderApp(documentPage, backend)

    await actor.click(await screen.findByRole('link', { name: 'Edit' }))
    expect(await screen.findByLabelText('Markdown')).toHaveValue('# Published 1')
    expect(screen.getByText('No changes since the published version')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Publish' })).toBeDisabled()
    expect(backend.writes).toHaveLength(0)
    await actor.type(screen.getByLabelText('Markdown'), ' next')
    await actor.click(screen.getByRole('button', { name: 'Save draft' }))

    expect(await screen.findByText('Unpublished changes')).toBeInTheDocument()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Publish' })).toBeEnabled())
  })

  it('offers the newer draft when someone saved before the publication', async () => {
    const actor = userEvent.setup()
    const backend = knowledgeBackend()
    await renderApp(editPage, backend)
    const publish = await screen.findByRole('button', { name: 'Publish' })
    Object.assign(backend.state.draft, { body: 'Theirs', revision: 2 })

    await actor.click(publish)
    expect(await screen.findByRole('alert')).toHaveTextContent('Someone else saved this draft.')
    await actor.click(screen.getByRole('button', { name: 'Reload draft' }))

    await waitFor(() => expect(screen.getByLabelText('Markdown')).toHaveValue('Theirs'))
    expect(backend.state.versions).toHaveLength(0)
  })

  it('rolls back after confirmation by publishing the earlier version again', async () => {
    const actor = userEvent.setup()
    const backend = knowledgeBackend()
    backend.state.versions.push(version(1), version(2))
    Object.assign(backend.state, { hasDraft: false })
    const { router } = await renderApp(`${documentPage}/versions/version-1`, backend)

    await actor.click(await screen.findByRole('button', { name: 'Roll back to this version' }))
    expect(backend.writes).toHaveLength(0)
    await actor.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Roll back' }))

    await waitFor(() => expect(router.state.location.pathname).toBe(documentPage))
    expect(await screen.findByText(/Published v3/)).toBeInTheDocument()
    const published = screen.getByRole('article', { name: 'Document content' })
    expect(within(published).getByRole('heading', { name: 'Published 1' })).toBeInTheDocument()
    expect(backend.writes[0]!.body).toEqual({ revision: 1 })
  })

  it('reads the document again after a refused rollback', async () => {
    const actor = userEvent.setup()
    const backend = knowledgeBackend()
    backend.state.versions.push(version(1), version(2))
    Object.assign(backend.state, { hasDraft: false })
    await renderApp(`${documentPage}/versions/version-1`, backend)
    await screen.findByRole('button', { name: 'Roll back to this version' })
    Object.assign(backend.state, { hasDraft: true })
    backend.state.document.revision = 2

    await actor.click(screen.getByRole('button', { name: 'Roll back to this version' }))
    const dialog = await screen.findByRole('dialog')
    await actor.click(within(dialog).getByRole('button', { name: 'Roll back' }))
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('The document changed.')
    await actor.click(within(dialog).getByRole('button', { name: 'Cancel' }))

    expect(await screen.findByText(/Publish them before you roll back/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Roll back to this version' })).not.toBeInTheDocument()
  })
})

describe('Document editor', () => {
  it('saves the draft from its own revision and offers nothing to save afterwards', async () => {
    const actor = userEvent.setup()
    const backend = knowledgeBackend()
    await renderApp(editPage, backend)
    const save = await screen.findByRole('button', { name: 'Save draft' })
    expect(save).toBeDisabled()

    await actor.type(screen.getByLabelText('Markdown'), ' first')
    expect(screen.getByText('Unsaved changes')).toBeInTheDocument()
    await actor.click(save)

    expect(await screen.findByText(/^Saved by Alice Chen/)).toBeInTheDocument()
    expect(save).toBeDisabled()
    expect(backend.writes[0]!.body).toMatchObject({ body: '# Steps first', tags: ['database'], revision: 1 })
    await actor.type(screen.getByLabelText('Markdown'), ' second')
    await actor.click(save)
    await waitFor(() => expect(backend.writes[1]?.body).toMatchObject({ revision: 2 }))
  })

  it('keeps text typed while a save is on its way', async () => {
    const actor = userEvent.setup()
    const reply = deferred<Response>()
    const backend = knowledgeBackend({ handlers: { [`PUT ${api}/documents/${DOCUMENT}/draft`]: () => reply.promise } })
    await renderApp(editPage, backend)

    await actor.type(await screen.findByLabelText('Markdown'), ' one')
    await actor.click(screen.getByRole('button', { name: 'Save draft' }))
    await actor.type(screen.getByLabelText('Markdown'), ' two')
    Object.assign(backend.state.draft, { body: '# Steps one', revision: 2 })
    reply.resolve(json(backend.state.draft))

    expect(await screen.findByRole('button', { name: 'Save draft' })).toBeEnabled()
    expect(screen.getByLabelText('Markdown')).toHaveValue('# Steps one two')
  })

  it('keeps the edits after a conflict until the owner discards them', async () => {
    const actor = userEvent.setup()
    const backend = knowledgeBackend()
    await renderApp(editPage, backend)
    await actor.type(await screen.findByLabelText('Markdown'), ' mine')
    Object.assign(backend.state.draft, { body: 'Theirs', revision: 2 })

    await actor.click(screen.getByRole('button', { name: 'Save draft' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Someone else saved this draft.')
    expect(screen.getByLabelText('Markdown')).toHaveValue('# Steps mine')
    await actor.click(screen.getByRole('button', { name: 'Discard my edits and reload' }))

    await waitFor(() => expect(screen.getByLabelText('Markdown')).toHaveValue('Theirs'))
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Save draft' })).toBeDisabled()
  })

  it('warns before unsaved edits are lost by leaving or reloading', async () => {
    const actor = userEvent.setup()
    const { router } = await renderApp(editPage, knowledgeBackend())
    await actor.type(await screen.findByLabelText('Markdown'), ' mine')
    const back = within(screen.getByRole('main')).getByRole('link', { name: 'Knowledge' })

    const unload = new Event('beforeunload', { cancelable: true })
    window.dispatchEvent(unload)
    expect(unload.defaultPrevented).toBe(true)

    await actor.click(back)
    await actor.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Keep editing' }))
    expect(router.state.location.pathname).toBe(editPage)
    expect(screen.getByLabelText('Markdown')).toHaveValue('# Steps mine')

    await actor.click(back)
    await actor.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Leave without saving' }))
    await waitFor(() => expect(router.state.location.pathname).toBe(knowledge))
  })

  it('leaves at once when nothing changed', async () => {
    const actor = userEvent.setup()
    const { router } = await renderApp(editPage, knowledgeBackend())
    await screen.findByLabelText('Markdown')

    await actor.click(within(screen.getByRole('main')).getByRole('link', { name: 'Knowledge' }))

    await waitFor(() => expect(router.state.location.pathname).toBe(knowledge))
  })

  it('moves the document and turns AI Retrieval off without touching unsaved text', async () => {
    const actor = userEvent.setup()
    const backend = knowledgeBackend()
    await renderApp(editPage, backend)
    await actor.type(await screen.findByLabelText('Markdown'), ' mine')

    await waitFor(() => expect(screen.getByLabelText('Knowledge base')).toBeEnabled())
    expect(screen.getByRole('button', { name: 'Move' })).toBeDisabled()
    await actor.selectOptions(screen.getByLabelText('Knowledge base'), 'Archive')
    await actor.click(screen.getByRole('button', { name: 'Move' }))
    expect(await screen.findByText(/AI Retrieval is off for Archive/)).toBeInTheDocument()
    await actor.click(screen.getByLabelText('AI Retrieval'))
    await waitFor(() => expect(screen.getByLabelText('AI Retrieval')).not.toBeChecked())

    expect(backend.writes.map(({ body }) => body)).toEqual([
      { knowledgeBaseId: ARCHIVE, revision: 1 },
      { enabled: false, revision: 2 },
    ])
    expect(screen.getByLabelText('Markdown')).toHaveValue('# Steps mine')
  })

  it('reloads the settings after someone else changed them', async () => {
    const actor = userEvent.setup()
    const backend = knowledgeBackend()
    await renderApp(editPage, backend)
    await screen.findByLabelText('Markdown')
    Object.assign(backend.state.document, { enabled: false, revision: 2 })

    await actor.click(screen.getByLabelText('AI Retrieval'))
    expect(await screen.findByRole('alert')).toHaveTextContent('The document changed.')
    await actor.click(screen.getByRole('button', { name: 'Reload settings' }))

    await waitFor(() => expect(screen.getByLabelText('AI Retrieval')).not.toBeChecked())
    await waitFor(() => expect(screen.queryByRole('alert')).not.toBeInTheDocument())
  })

  it('deletes the document after confirmation, even with unsaved edits', async () => {
    const actor = userEvent.setup()
    const backend = knowledgeBackend()
    const { router } = await renderApp(editPage, backend)
    await actor.type(await screen.findByLabelText('Markdown'), ' mine')

    await actor.click(screen.getByRole('button', { name: 'Delete' }))
    expect(backend.writes).toHaveLength(0)
    await actor.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Delete' }))

    await waitFor(() => expect(router.state.location.pathname).toBe(knowledge))
    expect(screen.queryByText('Leave without saving?')).not.toBeInTheDocument()
    expect(await screen.findByText('No documents yet')).toBeInTheDocument()
  })

  it('says when the document does not exist', async () => {
    const backend = knowledgeBackend()
    backend.state.isDeleted = true
    await renderApp(editPage, backend)

    expect(await screen.findByText('Document not found')).toBeInTheDocument()
  })
})
