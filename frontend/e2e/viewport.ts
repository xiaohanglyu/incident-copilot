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
