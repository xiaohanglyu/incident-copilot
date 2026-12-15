import { expect, test, type Page } from '@playwright/test'

/** Test accounts in keycloak/incident-copilot-realm.json. */
export const ACCOUNTS = {
  alice: { username: 'alice', name: 'Alice Chen' },
  carol: { username: 'carol', name: 'Carol Diaz' },
} as const

const PASSWORD = process.env.KEYCLOAK_TEST_USER_PASSWORD

/** Call at the top of a live spec file: without the password every test there is skipped. */
export function requirePassword() {
  test.skip(!PASSWORD, 'Set KEYCLOAK_TEST_USER_PASSWORD to the test users’ password to run the live suite.')
}

/** Starts at the app, signs in on the Keycloak page and returns to Home. */
export async function signIn(page: Page, account: keyof typeof ACCOUNTS) {
  await page.goto('/')
  await page.getByRole('link', { name: 'Sign in' }).click()
  await expect(page).toHaveURL(/\/realms\/incident-copilot\//)
  await page.locator('#username').fill(ACCOUNTS[account].username)
  await page.locator('#password').fill(PASSWORD!)
  await page.locator('#kc-login').click()
  await expect(page).toHaveURL('http://localhost:5173/')
}
