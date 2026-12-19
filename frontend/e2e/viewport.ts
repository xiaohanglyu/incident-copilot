import { expect, type Locator, type Page, type TestInfo } from '@playwright/test'

export const isPhone = (testInfo: TestInfo) => testInfo.project.name.startsWith('phone')

/** Taps on touch screens and clicks elsewhere. */
export async function press(target: Locator, testInfo: TestInfo) {
  if (isPhone(testInfo)) await target.tap()
  else await target.click()
}

/** The page never scrolls sideways. */
export async function expectNoHorizontalScroll(page: Page) {
  const widths = await page.evaluate(() => ({
    document: document.documentElement.scrollWidth,
    viewport: document.documentElement.clientWidth,
  }))
  expect(widths.document).toBeLessThanOrEqual(widths.viewport)
}

/** Runs an action inside the navigation: the drawer on phones, the sidebar on desktop. */
export async function inNavigation<T>(page: Page, testInfo: TestInfo, action: (navigation: Locator) => Promise<T>): Promise<T> {
  if (!isPhone(testInfo)) return action(page.locator('aside'))
  await press(page.getByRole('button', { name: 'Open navigation' }), testInfo)
  const drawer = page.getByRole('dialog', { name: 'Navigation' })
  await expect(drawer).toBeVisible()
  return action(drawer)
}
