import { expect, test } from '@playwright/test'
import { expectNoHorizontalScroll, isPhone, press } from './viewport'

test.describe('navigation', () => {
  test('phones open the drawer, select Home and dismiss it', async ({ page }, testInfo) => {
    test.skip(!isPhone(testInfo), 'phones only')
    await page.goto('/no/such/page')
    const trigger = page.getByRole('button', { name: 'Open navigation' })
    const drawer = page.getByRole('dialog', { name: 'Navigation' })
    await expect(page.getByRole('navigation', { name: 'Main' })).toBeHidden()

    await press(trigger, testInfo)
    await expect(drawer).toBeVisible()
    await press(drawer.getByRole('link', { name: 'Home' }), testInfo)
    await expect(drawer).toBeHidden()
    await expect(page).toHaveURL('/')
    await expect(page.getByRole('heading', { level: 1, name: 'Home' })).toBeVisible()

    await press(trigger, testInfo)
    await expect(drawer.getByRole('link', { name: 'Home' })).toHaveAttribute('aria-current', 'page')
    await press(drawer.getByRole('button', { name: 'Close navigation' }), testInfo)
    await expect(drawer).toBeHidden()
    await expect(trigger).toBeFocused()

    await press(trigger, testInfo)
    await expect(drawer).toBeVisible()
    // Radix ignores outside clicks until the opening animation ends.
    await drawer.evaluate((element) => Promise.all(element.getAnimations().map((animation) => animation.finished)))
    await page.mouse.click(350, 400)
    await expect(drawer).toBeHidden()
  })

  test('the drawer keeps focus inside, closes on Escape and returns focus', async ({ page }, testInfo) => {
    test.skip(!isPhone(testInfo), 'phones only')
    await page.goto('/')
    const trigger = page.getByRole('button', { name: 'Open navigation' })
    await trigger.focus()
    await page.keyboard.press('Enter')
    const drawer = page.getByRole('dialog', { name: 'Navigation' })
    await expect(drawer).toBeVisible()

    for (let step = 0; step < 4; step++) {
      await page.keyboard.press('Tab')
      expect(await drawer.evaluate((element) => element.contains(document.activeElement))).toBe(true)
    }
    await page.keyboard.press('Escape')
    await expect(drawer).toBeHidden()
    await expect(trigger).toBeFocused()
  })

  test('desktop keeps the sidebar visible and marks the current page', async ({ page }, testInfo) => {
    test.skip(isPhone(testInfo), 'desktop only')
    await page.goto('/')
    const sidebar = page.getByRole('navigation', { name: 'Main' })

    await expect(sidebar).toBeVisible()
    await expect(page.getByRole('button', { name: 'Open navigation' })).toBeHidden()
    await expect(sidebar.getByRole('link', { name: 'Home' })).toHaveAttribute('aria-current', 'page')

    await page.goto('/no/such/page')
    await expect(sidebar).toBeVisible()
    await expect(sidebar.getByRole('link', { name: 'Home' })).not.toHaveAttribute('aria-current', 'page')
  })
})

test.describe('fixtures', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/__fixtures')
    await expect(page.getByRole('table', { name: 'Incidents' })).toBeVisible()
  })

  test('long titles, wide tables and long errors fit the viewport', async ({ page }, testInfo) => {
    await expect(page.getByRole('heading', { level: 1 })).toContainText('Component fixtures for long page titles')
    await expect(page.getByRole('alert')).toContainText('connection_reset_by_peer')
    await expectNoHorizontalScroll(page)

    const lastColumn = page.getByRole('columnheader', { name: 'Summary' })
    await lastColumn.scrollIntoViewIfNeeded()
    await expect(lastColumn).toBeInViewport()
    await expectNoHorizontalScroll(page)

    const pagination = page.getByRole('navigation', { name: 'Pagination' })
    await press(pagination.getByRole('button', { name: 'Next' }), testInfo)
    await expect(pagination).toContainText('Page 2 of 3')
    await press(pagination.getByRole('button', { name: 'Next' }), testInfo)
    await expect(pagination).toContainText('Page 3 of 3')
    await expect(pagination.getByRole('button', { name: 'Next' })).toBeDisabled()
    await expect(page.getByRole('cell', { name: 'INC-1022' })).toBeVisible()
  })

  test('a form shows errors by its fields and its dialog actions stay reachable', async ({ page }, testInfo) => {
    const name = page.getByLabel('Project name')
    const submit = page.getByRole('button', { name: 'Create project' })

    await press(submit, testInfo)
    await expect(name).toHaveAccessibleDescription('Enter a project name.')
    await expect(page.getByLabel('Environment')).toHaveAccessibleDescription('Choose an environment.')
    await expect(page.getByText('Enter a project name.')).toBeVisible()

    await name.fill('Commerce')
    await page.getByLabel('Environment').selectOption('production')
    await press(submit, testInfo)
    await expect(name).not.toHaveAttribute('aria-invalid')

    const dialog = page.getByRole('dialog', { name: 'Create this project?' })
    await expect(dialog).toBeVisible()
    const create = dialog.getByRole('button', { name: 'Create', exact: true })
    await create.scrollIntoViewIfNeeded()
    await expect(create).toBeInViewport()
    await press(create, testInfo)
    await expect(dialog).toBeHidden()
    await expect(page.getByText('Created Commerce')).toBeVisible()
    await expectNoHorizontalScroll(page)
  })

  test('keyboard users reach controls, close dialogs with Escape and return to the trigger', async ({ page }, testInfo) => {
    test.skip(isPhone(testInfo), 'keyboard and pointer on desktop')
    const name = page.getByLabel('Project name')
    await name.focus()
    await page.keyboard.type('Payments')
    await page.keyboard.press('Tab')
    await expect(page.getByLabel('Environment')).toBeFocused()
    await page.getByLabel('Environment').selectOption('staging')
    await page.keyboard.press('Tab')
    const submit = page.getByRole('button', { name: 'Create project' })
    await expect(submit).toBeFocused()

    await page.keyboard.press('Enter')
    const dialog = page.getByRole('dialog', { name: 'Create this project?' })
    await expect(dialog).toBeVisible()
    await page.keyboard.press('Escape')
    await expect(dialog).toBeHidden()
    await expect(submit).toBeFocused()
  })

  test('status reads the same without color', async ({ page }) => {
    for (const status of ['Active', 'Investigating', 'Failed', 'Disabled']) {
      await expect(page.getByText(status, { exact: true }).first()).toBeVisible()
    }
  })
})

test('fixtures are not linked from the navigation', async ({ page }) => {
  await page.goto('/')
  await expect(page.locator('a[href="/__fixtures"]')).toHaveCount(0)
})
