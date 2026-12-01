// Web step of the Android suites: a department's approval levels (Account Hub → Approvers) set by the department's name AS
// THE WEB LISTS IT. The phone shows a department one way ("Post Production") and the web's Approvers list another
// ("Post-Production"); the shared setDeptLevels needs the web's spelling (it looks for a row starting with it), so the
// web row is found first, ignoring case, spaces and punctuation (23 Nov: the PO SEED timed out on "Post Production").
// Then the iOS kits' own setDeptLevels does the change. Returns setDeptLevels' { before, saved } plus { webDept }.
import { MODULES, openApprovers } from '../../../zillit_web/e2e/approvers/ap.js'
import { setDeptLevels } from '../../../ios-e2e/shared/web-admin.js'

const norm = (s) => String(s || '').toLowerCase().replace(/[^a-z0-9]/g, '')

/** The department's name as the module's Approvers list shows it (its row text before DEFAULT / CUSTOM / L1 …). */
export async function webDepartment(page, moduleId, dept) {
  const module = MODULES.find((m) => m.id === moduleId)
  if (!module) throw new Error(`No approver module "${moduleId}"`)
  await openApprovers(page, 'a', module)
  const box = page.getByPlaceholder('Search departments…')
  const want = norm(dept)
  // Search by the first word (letters only), which both spellings share.
  const first = (String(dept).match(/[A-Za-z]+/) || [''])[0]
  await box.fill(first)
  await page.waitForTimeout(1_200)
  const rows = (await page.locator('[role="button"]').allInnerTexts()).map((t) => t.replace(/\s+/g, ' ').trim())
  for (const r of rows) {
    const name = (r.match(/^(.*?)(?=\s+(DEFAULT|CUSTOM|OVERRIDE|NOT CONFIGURED|L\d)\b)/) || [null, r])[1].trim()
    if (norm(name) === want) return name
  }
  throw new Error(`no department matching "${dept}" on the ${module.label} Approvers list (searched "${first}": ${rows.filter((r) => norm(r).includes(norm(first))).slice(0, 8).join(' · ') || 'nothing'})`)
}

export async function setLevelsAs(page, moduleId, dept, users) {
  const webDept = await webDepartment(page, moduleId, dept)
  return { ...(await setDeptLevels(page, moduleId, webDept, users)), webDept }
}
