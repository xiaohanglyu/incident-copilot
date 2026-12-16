import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { Grants } from '@/features/access/grants'
import type { Project } from '@/features/projects/project-api'
import { renderApp } from '@/test/render-app'
import { apiError, eventStream, json, page, testBackend, type TestRequest } from '@/test/test-backend'
import type { ChatModel } from './chat-api'

const PROJECT = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
const OTHER = 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb'
const MESSAGES = `/api/v1/projects/${PROJECT}/chat/messages`

const project = (id: string, name: string, status: Project['status'] = 'ACTIVE'): Project => ({
  id,
  name,
  description: null,
  status,
  createdAt: '2026-01-01T00:00:00Z',
  updatedAt: '2026-01-01T00:00:00Z',
})

function stakeholderOf(...projectIds: string[]): Grants {
  return {
    roles: projectIds.map((projectId) => ({ role: 'STAKEHOLDER', projectId })),
    permissions: projectIds.map((projectId) => ({ permission: 'VIEW_PROJECT', scope: 'PROJECT', projectId })),
  }
}

// Twelve models, so the selector needs a second page; two share a display name.
const models: ChatModel[] = [
  { id: 'alpha-chat', displayName: 'Shared Chat' },
  { id: 'beta-chat', displayName: 'Shared Chat' },
  ...Array.from({ length: 10 }, (_, index) => ({ id: `model-${index + 10}`, displayName: `Model ${index + 10}` })),
]

/** Pages of ten whatever the request asks for, so the client must follow the pages. */
function modelPages(items: ChatModel[]) {
  return ({ search }: TestRequest) => page(items, new URLSearchParams({ page: search.get('page') ?? '0', size: '10' }))
}

type Handlers = NonNullable<Parameters<typeof testBackend>[0]>['handlers']

function chatBackend(handlers: Handlers = {}, status: Project['status'] = 'ACTIVE') {
  return testBackend({
    grants: stakeholderOf(PROJECT, OTHER),
    handlers: {
      'GET /api/v1/projects': ({ search }) => page([project(PROJECT, 'Checkout', status), project(OTHER, 'Billing')], search),
      [`GET /api/v1/projects/${PROJECT}`]: () => json(project(PROJECT, 'Checkout', status)),
      [`GET /api/v1/projects/${OTHER}`]: () => json(project(OTHER, 'Billing')),
      [`GET /api/v1/projects/${PROJECT}/models`]: modelPages(models),
      [`GET /api/v1/projects/${OTHER}/models`]: modelPages(models),
      ...handlers,
    },
  })
}

async function openChat(backend = chatBackend(), path = `/projects/${PROJECT}/chat`) {
  const app = await renderApp(path, backend)
  await screen.findByRole('combobox', { name: 'Model' })
  return app
}

async function compose(modelLabel: string, prompt: string) {
  const user = userEvent.setup()
  await user.selectOptions(screen.getByRole('combobox', { name: 'Model' }), modelLabel)
  await user.type(screen.getByRole('textbox', { name: 'Prompt' }), prompt)
  return user
}

const sendButton = () => screen.getByRole('button', { name: 'Send' })
const reply = () => screen.getByRole('region', { name: 'Reply' })

describe('Project Chat', () => {
  it('shows the project, says the model gets no project data, and lists every model', async () => {
    const backend = chatBackend()
    await openChat(backend)

    expect(screen.getByRole('heading', { name: 'Checkout' })).toBeInTheDocument()
    expect(screen.getByText(/does not see this project's data, its incidents, or your earlier messages/)).toBeInTheDocument()
    expect(await within(screen.getByRole('navigation', { name: 'Project' })).findByRole('link', { name: 'Project Chat' })).toHaveAttribute(
      'href',
      `/projects/${PROJECT}/chat`,
    )

    const options = within(screen.getByRole('combobox', { name: 'Model' })).getAllByRole('option')
    expect(options.map((option) => option.textContent)).toEqual([
      'Choose a model…',
      'Shared Chat (alpha-chat)',
      'Shared Chat (beta-chat)',
      ...Array.from({ length: 10 }, (_, index) => `Model ${index + 10}`),
    ])
    expect(backend.calls('GET', `/api/v1/projects/${PROJECT}/models`)).toHaveLength(2)
    expect(screen.getByRole('checkbox', { name: 'Show the reply as it is written' })).toBeChecked()
  })

  it('enables Send only with a model and a prompt that is not blank', async () => {
    await openChat()
    const user = userEvent.setup()

    expect(sendButton()).toBeDisabled()
    await user.type(screen.getByRole('textbox', { name: 'Prompt' }), '   \n ')
    expect(sendButton()).toBeDisabled()
    await user.selectOptions(screen.getByRole('combobox', { name: 'Model' }), 'Model 10')
    expect(sendButton()).toBeDisabled()
    await user.type(screen.getByRole('textbox', { name: 'Prompt' }), 'Hi')
    expect(sendButton()).toBeEnabled()
  })

  it('sends the prompt as typed and replaces the previous reply in whole-reply mode', async () => {
    const replies = ['First answer.', 'Second answer.']
    const backend = chatBackend({ [`POST ${MESSAGES}`]: () => json({ text: replies.shift() }) })
    await openChat(backend)
    const user = await compose('Shared Chat (beta-chat)', 'Explain:{Enter}  latency is back')
    await user.click(screen.getByRole('checkbox', { name: 'Show the reply as it is written' }))

    await user.click(sendButton())
    expect(await within(reply()).findByText('First answer.')).toBeInTheDocument()
    await user.click(sendButton())
    expect(await within(reply()).findByText('Second answer.')).toBeInTheDocument()

    expect(within(reply()).queryByText('First answer.')).not.toBeInTheDocument()
    const sent = backend.calls('POST', MESSAGES).map(([, init]) => init)
    expect(sent).toHaveLength(2)
    expect(JSON.parse(String(sent[0]?.body))).toEqual({ modelId: 'beta-chat', prompt: 'Explain:\n  latency is back' })
    expect(sent[0]?.headers).toMatchObject({ Accept: 'application/json' })
  })

  it('streams the reply, keeps the text when stopped, and ignores what arrives later', async () => {
    let stream: ReturnType<typeof eventStream> | undefined
    let signal: AbortSignal | undefined
    const backend = chatBackend({
      [`POST ${MESSAGES}`]: (request) => {
        signal = request.signal
        stream = eventStream(request.signal)
        return stream.response
      },
    })
    await openChat(backend)
    const user = await compose('Model 10', 'Hello')

    await user.click(sendButton())
    await act(async () => stream!.write('event: delta\ndata: {"text":"<b>Requests</b> are"}\n\n'))
    expect(await within(reply()).findByText('<b>Requests</b> are')).toBeInTheDocument()
    expect(within(reply()).getByText('Generating…')).toBeInTheDocument()
    expect(sendButton()).toBeDisabled()

    await user.click(screen.getByRole('button', { name: 'Stop' }))
    await act(async () => stream!.write('event: delta\ndata: {"text":" back."}\n\n'))

    expect(signal?.aborted).toBe(true)
    expect(within(reply()).getByText('Stopped.')).toBeInTheDocument()
    expect(within(reply()).getByText('Incomplete')).toBeInTheDocument()
    expect(within(reply()).getByText('<b>Requests</b> are')).toBeInTheDocument()
    expect(reply().querySelector('b')).toBeNull()
    expect(screen.queryByRole('button', { name: 'Stop' })).not.toBeInTheDocument()
    expect(sendButton()).toBeEnabled()
    expect(backend.calls('POST', MESSAGES)).toHaveLength(1)
  })

  it('labels a reply cut short by a timeout or an interruption as incomplete, without sending again', async () => {
    const endings = [
      'event: error\ndata: {"code":"MODEL_TIMEOUT","message":"The model timed out.","requestId":"req-7"}\n\n',
      '',
    ]
    const backend = chatBackend({
      [`POST ${MESSAGES}`]: (request) => {
        const stream = eventStream(request.signal)
        stream.write('event: delta\ndata: {"text":"Partial text"}\n\n')
        stream.write(endings.shift()!)
        stream.close()
        return stream.response
      },
    })
    await openChat(backend)
    const user = await compose('Model 10', 'Hello')

    await user.click(sendButton())
    expect(await within(reply()).findByText('The model took too long')).toBeInTheDocument()
    expect(within(reply()).getByText('The model timed out.')).toBeInTheDocument()
    expect(within(reply()).getByText('req-7')).toBeInTheDocument()
    expect(within(reply()).getByText('Partial text')).toBeInTheDocument()
    expect(within(reply()).getByText('Incomplete')).toBeInTheDocument()
    expect(sendButton()).toBeEnabled()

    await user.click(sendButton())
    expect(await within(reply()).findByText(/stopped before it finished/)).toBeInTheDocument()
    expect(within(reply()).getByText('Incomplete')).toBeInTheDocument()

    await new Promise((resolve) => setTimeout(resolve, 50))
    expect(backend.calls('POST', MESSAGES)).toHaveLength(2)
  })

  it('keeps a model that became unavailable selected and refreshes the list', async () => {
    let available = models
    const backend = chatBackend({
      [`GET /api/v1/projects/${PROJECT}/models`]: (request) => modelPages(available)(request),
      [`POST ${MESSAGES}`]: () => apiError(409, 'MODEL_UNAVAILABLE', 'The model is not available.'),
    })
    await openChat(backend)
    const user = await compose('Model 10', 'Hello')
    available = models.filter((model) => model.id !== 'model-10')

    await user.click(sendButton())

    expect(await within(reply()).findByText('The model is not available.')).toBeInTheDocument()
    expect(await screen.findByRole('option', { name: 'No longer available (model-10)' })).toBeInTheDocument()
    expect(screen.getByRole('combobox', { name: 'Model' })).toHaveValue('model-10')
    expect(backend.calls('POST', MESSAGES)).toHaveLength(1)
  })

  it('offers a retry when the models fail to load, and says when there are none', async () => {
    let answers = [() => apiError(503, 'SERVICE_UNAVAILABLE', 'Try later.'), () => page([], new URLSearchParams())]
    await renderApp(`/projects/${PROJECT}/chat`, chatBackend({ [`GET /api/v1/projects/${PROJECT}/models`]: () => answers.shift()!() }))

    expect(await screen.findByText("We couldn't load the models")).toBeInTheDocument()
    await userEvent.setup().click(screen.getByRole('button', { name: 'Try again' }))

    expect(await screen.findByText('No models are available')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Send' })).not.toBeInTheDocument()
    answers = []
  })

  it('stays off in a disabled project and leaves it out of the navigation', async () => {
    await renderApp(`/projects/${PROJECT}/chat`, chatBackend({}, 'DISABLED'))

    expect(await screen.findByText('Project Chat is off for this project')).toBeInTheDocument()
    const projectNavigation = screen.getByRole('navigation', { name: 'Project' })
    expect(within(projectNavigation).getByRole('link', { name: 'Overview' })).toBeInTheDocument()
    expect(within(projectNavigation).queryByRole('link', { name: 'Project Chat' })).not.toBeInTheDocument()
  })

  it('stops the reply and forgets everything when the user switches projects', async () => {
    let signal: AbortSignal | undefined
    const backend = chatBackend({
      [`POST ${MESSAGES}`]: (request) => {
        signal = request.signal
        const stream = eventStream(request.signal)
        stream.write('event: delta\ndata: {"text":"Checkout secret"}\n\n')
        return stream.response
      },
    })
    const { router } = await openChat(backend)
    const user = await compose('Model 10', 'About checkout')
    await user.click(sendButton())
    expect(await within(reply()).findByText('Checkout secret')).toBeInTheDocument()

    await act(() => router.navigate(`/projects/${OTHER}/chat`))

    expect(await screen.findByRole('heading', { name: 'Billing' })).toBeInTheDocument()
    await screen.findByRole('combobox', { name: 'Model' })
    expect(signal?.aborted).toBe(true)
    expect(screen.queryByText('Checkout secret')).not.toBeInTheDocument()
    expect(screen.queryByRole('region', { name: 'Reply' })).not.toBeInTheDocument()
    expect(screen.getByRole('textbox', { name: 'Prompt' })).toHaveValue('')
    expect(screen.getByRole('combobox', { name: 'Model' })).toHaveValue('')
  })

  it('stops the reply and clears the page when the session ends', async () => {
    let signal: AbortSignal | undefined
    const backend = chatBackend({
      [`POST ${MESSAGES}`]: (request) => {
        signal = request.signal
        const stream = eventStream(request.signal)
        stream.write('event: delta\ndata: {"text":"Before sign-out"}\n\n')
        return stream.response
      },
    })
    const { session } = await openChat(backend)
    const user = await compose('Model 10', 'Hello')
    await user.click(sendButton())
    expect(await within(reply()).findByText('Before sign-out')).toBeInTheDocument()

    await act(() => session.logout())

    await waitFor(() => expect(signal?.aborted).toBe(true))
    expect(screen.queryByText('Before sign-out')).not.toBeInTheDocument()
    expect(screen.queryByRole('textbox', { name: 'Prompt' })).not.toBeInTheDocument()
  })
})
