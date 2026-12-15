import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { describe, expect, it } from 'vitest'
import { routes } from './routes'

function renderAt(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(<RouterProvider router={router} />)
  return router
}

describe('application routes', () => {
  it('shows Home at / and marks it as the current page', async () => {
    renderAt('/')

    expect(await screen.findByRole('heading', { level: 1, name: 'Home' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Welcome to Incident Copilot' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Home' })).toHaveAttribute('aria-current', 'page')
    expect(document.title).toBe('Home · Incident Copilot')
  })

  it('shows the not-found page for an unknown URL and links back home', async () => {
    const router = renderAt('/no/such/page')
    expect(await screen.findByRole('heading', { level: 1, name: 'Page not found' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Home' })).not.toHaveAttribute('aria-current')

    await userEvent.click(screen.getByRole('link', { name: 'Go to Home' }))

    expect(router.state.location.pathname).toBe('/')
    expect(await screen.findByRole('heading', { name: 'Welcome to Incident Copilot' })).toBeInTheDocument()
  })

  it('lists only routes that exist in the navigation', async () => {
    renderAt('/')

    const navigation = await screen.findByRole('navigation', { name: 'Main' })
    expect(within(navigation).getAllByRole('link').map((link) => link.textContent)).toEqual(['Home'])
  })
})

describe('navigation drawer', () => {
  it('closes after a page is selected', async () => {
    const router = renderAt('/no/such/page')
    await userEvent.click(await screen.findByRole('button', { name: 'Open navigation' }))
    const drawer = screen.getByRole('dialog', { name: 'Navigation' })

    await userEvent.click(within(drawer).getByRole('link', { name: 'Home' }))

    expect(screen.queryByRole('dialog', { name: 'Navigation' })).not.toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/')
  })

  it('closes on Escape and returns focus to its trigger', async () => {
    renderAt('/')
    const trigger = await screen.findByRole('button', { name: 'Open navigation' })
    await userEvent.click(trigger)
    expect(screen.getByRole('dialog', { name: 'Navigation' })).toBeInTheDocument()

    await userEvent.keyboard('{Escape}')

    expect(screen.queryByRole('dialog', { name: 'Navigation' })).not.toBeInTheDocument()
    expect(trigger).toHaveFocus()
  })

  it('closes from its labelled close button', async () => {
    renderAt('/')
    await userEvent.click(await screen.findByRole('button', { name: 'Open navigation' }))

    await userEvent.click(screen.getByRole('button', { name: 'Close navigation' }))

    expect(screen.queryByRole('dialog', { name: 'Navigation' })).not.toBeInTheDocument()
  })
})
