import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { renderApp } from '@/test/render-app'

async function renderAt(path: string) {
  return (await renderApp(path)).router
}

describe('application routes', () => {
  it('shows Home at / and marks it as the current page', async () => {
    await renderAt('/')

    expect(await screen.findByRole('heading', { level: 1, name: 'Home' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Welcome, Alice Chen' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Home' })).toHaveAttribute('aria-current', 'page')
    expect(document.title).toBe('Home · Incident Copilot')
  })

  it('shows the not-found page for an unknown URL and links back home', async () => {
    const router = await renderAt('/no/such/page')
    expect(await screen.findByRole('heading', { level: 1, name: 'Page not found' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Home' })).not.toHaveAttribute('aria-current')

    await userEvent.click(screen.getByRole('link', { name: 'Go to Home' }))

    expect(router.state.location.pathname).toBe('/')
    expect(await screen.findByRole('heading', { name: 'Welcome, Alice Chen' })).toBeInTheDocument()
  })

  it('shows only Home to a user without grants', async () => {
    await renderAt('/')

    const navigation = await screen.findByRole('navigation', { name: 'Main' })
    expect(within(navigation).getAllByRole('link').map((link) => link.textContent)).toEqual(['Home'])
  })
})

describe('navigation drawer', () => {
  it('closes after a page is selected', async () => {
    const router = await renderAt('/no/such/page')
    await userEvent.click(await screen.findByRole('button', { name: 'Open navigation' }))
    const drawer = screen.getByRole('dialog', { name: 'Navigation' })

    await userEvent.click(within(drawer).getByRole('link', { name: 'Home' }))

    expect(screen.queryByRole('dialog', { name: 'Navigation' })).not.toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/')
  })

  it('closes on Escape and returns focus to its trigger', async () => {
    await renderAt('/')
    const trigger = await screen.findByRole('button', { name: 'Open navigation' })
    await userEvent.click(trigger)
    expect(screen.getByRole('dialog', { name: 'Navigation' })).toBeInTheDocument()

    await userEvent.keyboard('{Escape}')

    expect(screen.queryByRole('dialog', { name: 'Navigation' })).not.toBeInTheDocument()
    expect(trigger).toHaveFocus()
  })

  it('closes from its labelled close button', async () => {
    await renderAt('/')
    await userEvent.click(await screen.findByRole('button', { name: 'Open navigation' }))

    await userEvent.click(screen.getByRole('button', { name: 'Close navigation' }))

    expect(screen.queryByRole('dialog', { name: 'Navigation' })).not.toBeInTheDocument()
  })
})
