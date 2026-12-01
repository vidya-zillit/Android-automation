// Web steps for the Android Invoices suite (tests/InvoicesTest.java) that the iOS kit's
// ios-e2e/invoices/web-steps.js doesn't have — the accountant side of AIN-08 … AIN-11 (user, 22 Nov:
// "Mobile only uploads the invoice, approves/rejects invoice and payment runs"; every accountant step runs
// on the web in the same run). They reuse the web Invoices kit's helpers (zillit_web/e2e/invoices/inv.js);
// run.mjs loads ios-e2e/invoices/web-steps.js first, which imports the same inv.js, so the web pages open in
// Account Hub Test. Nothing here writes the web kit's kit-state (the Android suite keeps its own).
//
// A step that can't be done THROWS (run.mjs then fails the case with the web's own text and a screenshot).
import {
  accept, addRunLevel, approvalPill, clearRunLevels, closeModal, confirmBox, field, openItemRow, openPage, openPayments, openReview,
  openRun, openSettings, PAGES, pickFrom, postInvoice, reviewValues, rowOf, runLevels, runModal, runRowText, savePanel, searchList,
  selectOnly, settingsPanel, squash, today, waitToast,
} from '../../../zillit_web/e2e/invoices/inv.js'

/** The Inbox review's Payment Method (the label shown, e.g. "Wire Transfer" / "Cheque"), read and closed (nothing saved). */
export async function reviewPayMethod(page, number) {
  await openPage(page, 'a', 'inbox')
  const modal = await openReview(page, number)
  if (!modal) throw new Error(`"${number}" isn't in the Invoice Inbox`)
  const v = await reviewValues(modal)
  const sel = field(modal, 'Payment Method').locator('select').first()
  const label = squash(await sel.evaluate((s) => s.options[s.selectedIndex]?.text || '').catch(() => ''))
  await closeModal(page, modal).catch(() => page.keyboard.press('Escape'))
  return { number: v.number, vendor: v.vendor, gross: v.gross, value: v.payMethod, payMethod: label }
}

/**
 * The Inbox review's reading of an invoice (web INV-05), read and closed (nothing saved): number, supplier (the
 * vendor box, or the "New vendor … will be created" note), invoice / due date (yyyy-mm-dd), net, tax, gross.
 */
export async function reading(page, number) {
  await openPage(page, 'a', 'inbox')
  const modal = await openReview(page, number)
  if (!modal) throw new Error(`"${number}" isn't in the Invoice Inbox`)
  const v = await reviewValues(modal)
  await closeModal(page, modal).catch(() => page.keyboard.press('Escape'))
  return v
}

/**
 * Inbox → the invoice → Department, Effective Date today (and Payment Method when given: bacs | faster | wire |
 * cheque) → Accept (answers "No PO Selected"). Throws when it isn't accepted.
 */
export async function acceptOnly(page, number, dept, payMethod = '') {
  await openPage(page, 'a', 'inbox')
  const modal = await openReview(page, number)
  if (!modal) throw new Error(`"${number}" isn't in the Invoice Inbox`)
  const before = await reviewValues(modal)
  await pickFrom(page, field(modal, 'Department').locator('[role="combobox"], button').first(), dept)
  await field(modal, 'Effective Date').locator('input[type="date"]').first().fill(today())
  if (payMethod) await field(modal, 'Payment Method').locator('select').first().selectOption(payMethod)
  const dialogs = await accept(page, modal)
  const said = `${dialogs.join(', ') || 'no dialogs'}; number "${before.number}", vendor "${before.vendor}", gross ${before.gross}, pay ${before.payMethod}`
  if (dialogs.some((d) => /^NOT accepted/.test(d))) throw new Error(`${number} not accepted: ${said}`)
  return { number: before.number, vendor: before.vendor, gross: before.gross, payMethod: before.payMethod, said: `accepted (${said})` }
}

/** Accept (department, today), then Pre-approval → tick it → bulk "Send for Approval"; returns the web Approval Queue row and its pill. */
export async function acceptAndSendPill(page, number, dept) {
  const a = await acceptOnly(page, number, dept)
  await openPage(page, 'a', 'matching')
  await searchList(page, PAGES.matching.search, number, PAGES.matching.empty)
  const box = page.getByRole('checkbox', { name: `Select ${number}` })
  if (!(await box.count())) throw new Error(`${number} isn't on Pre-approval after Accept ("${squash(await rowOf(page, number).innerText().catch(() => '')) || 'not listed'}")`)
  await box.first().click()
  await page.locator('.bulk-bar-enter, div.fixed').filter({ hasText: /selected/ }).getByRole('button', { name: /^(Send for Approval|Sending\.\.\.)$/ }).last().click()
  await page.waitForTimeout(3_000)
  await openPage(page, 'a', 'approval')
  const row = rowOf(page, number)
  const text = squash(await row.innerText().catch(() => ''))
  if (!text) throw new Error(`${number} isn't in the web Approval Queue after "Send for Approval"`)
  return { accepted: a.said, pill: await approvalPill(row), row: text.slice(0, 200) }
}

/**
 * Make a kit invoice payable: Accept (department, today, BACs) → Pre-approval "Override" (skips approval) →
 * Invoice Entry: one line on 12-001 at the gross, the first bank → Post to Ledger. Throws unless Posted Invoices
 * lists it "Ready to Pay".
 */
export async function postKitInvoice(page, number, dept, gross) {
  const a = await acceptOnly(page, number, dept, 'bacs')
  await openPage(page, 'a', 'matching')
  await searchList(page, PAGES.matching.search, number, PAGES.matching.empty)
  const row = rowOf(page, number)
  const ov = row.getByRole('button', { name: /^(Override|Overriding…)$/ })
  if (!(await ov.count())) throw new Error(`Pre-approval offers no "Override" on ${number}: "${squash(await row.innerText().catch(() => ''))}"`)
  await ov.first().click()
  await page.waitForTimeout(3_000)
  const amount = Number(a.gross) > 0 ? Number(a.gross) : Number(gross)
  const p = await postInvoice(page, 'a', { number, gross: amount })
  const said = `${a.said} · Override → Post: bank "${p.bank || 'none'}", ${p.alert || p.toast || 'no message'}${p.errors?.length ? ` (${p.errors.join(' / ')})` : ''} · Posted "${p.posted || 'not listed'}"`
  if (!p.opened) throw new Error(`${number} isn't in Invoice Entry after Override (${a.said})`)
  if (!/Ready to Pay/.test(p.posted || '')) throw new Error(`${number} not posted: ${said}`)
  return { gross: amount, said }
}

/**
 * Payment Runs → Open Items: every open item but `number` unticked (on every page) → "Create BACs Run" ONLY when
 * the pill reads "1 Selected" (it starts with every open item in the project ticked). Throws, creating nothing,
 * otherwise. Returns the run number ("PR-…") and its Active Runs row.
 */
export async function createRunFor(page, number) {
  await openPayments(page, 'a')
  const sel = await selectOnly(page, number)
  if (sel.pill !== 1 || !sel.kept) {
    throw new Error(`not created: the Open Items selection is "${sel.pill} Selected" (the kit's ${number} ${sel.kept ? 'ticked' : 'NOT found'}) — a run is created only for the kit's own invoice`)
  }
  const create = page.getByRole('button', { name: /^(Create BACs Run|Creating…)$/ }).first()
  if (!(await create.count()) || (await create.isDisabled())) {
    throw new Error(`"Create BACs Run" is ${(await create.count()) ? `off ("${await create.getAttribute('title')}")` : 'not shown'} with ${number} ticked`)
  }
  await create.click()
  const toast = await waitToast(page, 30_000)
  const m = runModal(page)
  await m.waitFor({ timeout: 30_000 }).catch(() => {})
  await page.getByText('Loading run details…').first().waitFor({ state: 'hidden', timeout: 30_000 }).catch(() => {})
  const detail = squash(await m.innerText().catch(() => ''))
  const run = (detail.match(/\bPR-\d+\b/) || [''])[0]
  if (!run) throw new Error(`"Create BACs Run" → ${toast || 'no message'}, but no run "PR-…" opened ("${detail.slice(0, 200)}")`)
  await page.keyboard.press('Escape').catch(() => {})
  const row = await runRowText(page, 'a', run)
  return { run, toast, pages: sel.pages, kept: sel.kept.slice(0, 160), holds: detail.includes(number), row: row.slice(0, 200) }
}

/** Active Runs → the run's row and, when it opens, its "Run rejected" banner ('' when none). */
export async function runState(page, run) {
  const row = await runRowText(page, 'a', run)
  let banner = ''
  if (row) {
    const m = await openRun(page, 'a', run)
    if (m) {
      banner = squash(await page.getByRole('alert').filter({ hasText: /Run rejected/ }).first().innerText().catch(() => ''))
      await page.keyboard.press('Escape').catch(() => {})
    }
  }
  return { row: row.slice(0, 200), banner }
}

/** Active Runs → the run → "Cancel run" → "Cancel payment run?" → Cancel run: whether it left Active Runs and the invoice is back in Open Items. */
export async function cancelRun(page, run, number) {
  const m = await openRun(page, 'a', run)
  if (!m) throw new Error(`Active Runs doesn't list ${run}`)
  await m.getByRole('button', { name: /^Cancel run$/ }).last().click()
  const box = confirmBox(page, 'Cancel payment run?')
  await box.waitFor({ timeout: 10_000 })
  const said = squash(await box.innerText().catch(() => ''))
  await box.getByRole('button', { name: /^(Cancel run|Cancelling…)$/ }).last().click()
  const toast = await waitToast(page, 20_000)
  await page.waitForTimeout(2_000)
  const row = await runRowText(page, 'a', run)
  await openPayments(page, 'a')
  const back = number ? await openItemRow(page, number) : ''
  return { confirm: said.slice(0, 200), toast, row: row.slice(0, 200), backInOpenItems: back.slice(0, 200) }
}

const levelsOf = async (page) => (await runLevels(page)).map((l) => ({ tier: l.tier, names: l.names, text: l.text }))

/**
 * Settings → Run Authorization: records the levels as they are, then sets ONE level, Level 1 = `who`
 * ({ name, designation }) → Save. Throws unless it reads back as that.
 */
export async function setRunLevel1(page, who) {
  if (!(await openSettings(page, 'a'))) throw new Error('Invoices Settings did not open (the web login must be a senior accountant)')
  const before = await levelsOf(page)
  if (before.length === 1 && before[0].names.length === 1 && before[0].text.includes(who.name)) return { before, after: before, said: 'already Level 1 = ' + who.name }
  await clearRunLevels(page)
  await addRunLevel(page, [who])
  const saved = await savePanel(page, 'runs')
  await openSettings(page, 'a')
  const after = await levelsOf(page)
  if (!saved.saved) throw new Error(`Run Authorization did not save: ${saved.said}`)
  if (after.length !== 1 || !after[0].text.includes(who.name)) throw new Error(`Run Authorization reads ${JSON.stringify(after.map((l) => l.text))} after saving Level 1 = ${who.name}`)
  return { before, after, said: saved.said }
}

/** Puts Run Authorization back exactly as recorded ([{ tier, names }]): every level removed, each re-added with its users, Save. */
export async function restoreRunLevels(page, levels) {
  if (!(await openSettings(page, 'a'))) throw new Error('Invoices Settings did not open')
  const want = levels || []
  const same = (now) => now.length === want.length
    && want.every((l, i) => (l.names || []).length === (now[i]?.names || []).length && (l.names || []).every((n) => (now[i]?.text || '').includes(n)))
  const start = await levelsOf(page)
  if (same(start)) return { same: true, said: 'already as recorded', now: start.map((l) => l.text) }
  await clearRunLevels(page)
  for (const l of want) {
    if ((l.names || []).length) await addRunLevel(page, l.names.map((name) => ({ name })))
    else {
      await settingsPanel(page, 'runs').getByTitle('Insert level here').last().click()
      await page.waitForTimeout(500)
    }
  }
  const saved = await savePanel(page, 'runs')
  await openSettings(page, 'a')
  const now = await levelsOf(page)
  return { same: same(now), said: saved.said, now: now.map((l) => l.text) }
}
