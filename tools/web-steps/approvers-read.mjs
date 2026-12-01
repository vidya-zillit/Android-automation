// Read-only web step of the Android suites: the Approvers page's department rows for a module as the web admin sees them
// (after typing `query` in "Search departments…"), so a kit can name a department exactly as the web lists it.
import { MODULES, openApprovers } from '../../../zillit_web/e2e/approvers/ap.js'

export async function departmentRows(page, moduleId, query) {
  const module = MODULES.find((m) => m.id === moduleId)
  if (!module) throw new Error(`No approver module "${moduleId}"`)
  await openApprovers(page, 'a', module)
  await page.getByPlaceholder('Search departments…').fill(query)
  await page.waitForTimeout(1_200)
  const rows = await page.locator('[role="button"]').allInnerTexts()
  return rows.map((t) => t.replace(/\s+/g, ' ').trim()).filter((t) => t.toLowerCase().includes(query.toLowerCase())).slice(0, 20)
}

/** The Approvers page's "Default Approval Levels" card for a module, as text (read only). */
export async function defaultLevels(page, moduleId) {
  const module = MODULES.find((m) => m.id === moduleId)
  if (!module) throw new Error(`No approver module "${moduleId}"`)
  await openApprovers(page, 'a', module)
  await page.waitForTimeout(1_500)
  const text = (await page.locator('main').first().innerText().catch(() => '')).replace(/\s+/g, ' ').trim()
  return (text.match(/Default Approval Levels[\s\S]{0,700}/) || [text.slice(0, 700)])[0]
}
