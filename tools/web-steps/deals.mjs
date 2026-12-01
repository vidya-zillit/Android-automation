// Read-only web step of the Android suites: a crew member's deals on Deal Memo → All Deals, as the web admin sees them
// ({ ref, crew, dept, status, period }), so a kit can check a precondition (e.g. Time Card's owner needs an Active deal
// that starts before the run's weeks) and say what's missing. Nothing is changed.
import { allRows, dealsSearch, openModule, statusWord } from '../../../zillit_web/e2e/deal-memo/dm.js'

export async function dealsOf(page, crewName) {
  await openModule(page, 'a', '/deals')
  await dealsSearch(page).fill(crewName)
  await page.waitForTimeout(1_500)
  return (await allRows(page)).filter((r) => String(r.crew || '').includes(crewName))
    .map((r) => ({ ref: r.ref ?? null, crew: r.crew, dept: r.dept, status: statusWord(r.status), period: r.period ?? null }))
}
