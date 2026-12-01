// Payroll web steps of the Android Time Card / Payroll suites (accountant side, on the web): lock a crew member's week
// (Final Approve & Lock), unlock it, post + pay it; read the crew's notes in Payroll Processing and the Run; send a
// pending week straight to the Run. They use the web Payroll kit's helpers (zillit_web/e2e/payroll/pay.js), loaded with
// a DYNAMIC import inside each step: a file or export that isn't there fails only that step ("web step missing: …").
// The Processing / Run steps are ported from zillit_web/e2e/payroll/e1-rules.spec.js (openOutstanding, weekCard,
// readNotes, openDrawer; PAY-42 / PAY-43). Run them with kit "payroll" (ios-e2e/payroll/web-steps.js points the web
// helpers at Account Hub Test). Weeks are UTC-midnight ms of the Monday; slot is the web kit's accountant slot ('a').
//
// pay.js (main session, 22 Nov):
//   lockWeek(page, slot, ownerName, weekStartMs) / unlockWeek(...)                  → { status, said }
//   postAndPayWeek(page, slot, ownerName, weekStartMs, { code, effective })        → { posted, paid, said }
//   runRowFor(page, slot, ownerName, weekStartMs)                                   → the Run row locator

const WEB = '../../../zillit_web/e2e/'
const PAY = 'payroll/pay.js'

/** pay.js, with the named exports this step needs, or a clear "web step missing" error. */
async function pay(step, names) {
  let mod
  try {
    mod = await import(WEB + PAY)
  } catch (e) {
    const msg = String(e?.message || e).split('\n')[0]
    if (e?.code === 'ERR_MODULE_NOT_FOUND' && msg.includes('pay.js')) throw new Error(`web step missing: ${step} (zillit_web/e2e/${PAY} isn't there)`)
    throw new Error(`web step ${step}: zillit_web/e2e/${PAY} didn't load: ${msg}`)
  }
  for (const n of names) {
    if (mod[n] === undefined) throw new Error(`web step missing: ${step} (${n} not exported yet by zillit_web/e2e/${PAY})`)
  }
  return mod
}

const esc = (s) => String(s).replace(/[.*+?^${}()|[\]\\]/g, '\\$&')

// ── ported from zillit_web/e2e/payroll/e1-rules.spec.js ─────────────────────────────────────────────

/** Processing → Outstanding → a crew member's row → the "Outstanding · {name}" modal (null when not listed). */
async function openOutstanding(P, page, slot, name, designation = '') {
  await P.openTile(page, slot, 'processing', 'Payroll Processing')
  await P.btn(page, /^\s*Outstanding\b/).click().catch(() => {})
  await page.waitForTimeout(1_500)
  await page.getByPlaceholder('Search crew, role…').fill(name).catch(() => {})
  await page.waitForTimeout(1_200)
  let row = page.locator('tr').filter({ hasText: name })
  if (designation) row = row.filter({ hasText: new RegExp(esc(designation), 'i') })
  row = row.first()
  if (!(await row.count())) return null
  await row.click()
  const m = P.portalWith(page, `Outstanding · ${name}`)
  if (!(await m.waitFor({ timeout: 15_000 }).then(() => true, () => false))) return null
  for (let t = 0; t < 30; t += 1) {
    if (/W\/S \d|No outstanding weeks for this crew member\.|Couldn't load outstanding weeks/.test(P.squash(await m.innerText().catch(() => '')))) break
    await page.waitForTimeout(1_000)
  }
  return m
}

/** In the Outstanding modal: the card of a week (its "W/S dd Mon" date). */
const weekCard = (P, m, start) => m.locator('div').filter({ hasText: new RegExp(`W/S\\s*${P.dayMonth(start).replace(/^0/, '0?')}`) })
  .filter({ has: m.page().locator('button').filter({ hasText: /View Time Card/ }) }).last()

/** The accountant's notes button ("View notes left on this timecard") → "Timecard Notes — {name}" → its text. */
async function readNotes(P, page, scope, name) {
  const nb = scope.getByTitle('View notes left on this timecard').first()
  if (!(await nb.count())) return 'no notes button'
  await nb.click()
  const m = P.portalWith(page, `Timecard Notes — ${name}`)
  if (!(await m.waitFor({ timeout: 10_000 }).then(() => true, () => false))) return 'no "Timecard Notes" dialog'
  // The dialog reads "No notes yet." until the timecard's notes arrive (24 Nov r14, ATC-54; the web kit's PAY-43 fix):
  // up to 10 s for it to fill.
  let t = ''
  for (let i = 0; i < 20; i += 1) {
    t = P.squash(await m.innerText().catch(() => ''))
    if (!/No notes yet/i.test(t)) break
    await page.waitForTimeout(500)
  }
  await m.getByRole('button', { name: 'Close' }).first().click().catch(() => page.keyboard.press('Escape'))
  return t
}

/** Payroll Run → the owner's row → its drawer (an <aside>). */
async function openDrawer(P, page, slot, owner, start) {
  const row = await P.runRowFor(page, slot, owner, start)
  if (!(await row.count())) throw new Error(`${owner} isn't on Payroll Run for the week of ${P.ymd(start)} ("${(await P.seen(page)).slice(0, 160)}")`)
  await row.locator('td').nth(1).click()
  const d = page.locator('aside').filter({ hasText: owner }).last()
  await d.waitFor({ timeout: 10_000 })
  // The drawer fetches the full timecard after it opens (its notes come with it), as the web kit's PAY-43 waits.
  await page.waitForLoadState('networkidle', { timeout: 30_000 }).catch(() => {})
  await page.waitForTimeout(2_000)
  return d
}
const closeDrawer = async (page, d) => d.getByRole('button', { name: 'Close' }).first().click().catch(() => page.keyboard.press('Escape'))

// ── steps ───────────────────────────────────────────────────────────────────────────────────────────

/** Payroll Run → the owner's row for the week → Final Approve & Lock. */
export async function lockWeek(page, slot, ownerName, weekStartMs) {
  const P = await pay('lockWeek', ['lockWeek'])
  return P.lockWeek(page, slot, ownerName, Number(weekStartMs))
}

/** Payroll Run → the owner's week → Unlock (back to final approved). */
export async function unlockWeek(page, slot, ownerName, weekStartMs) {
  const P = await pay('unlockWeek', ['unlockWeek'])
  return P.unlockWeek(page, slot, ownerName, Number(weekStartMs))
}

/** The owner's locked week → Mark Paid and Post to Ledger (posted is final). opts: { code, effective }. */
export async function postAndPayWeek(page, slot, ownerName, weekStartMs, opts) {
  const P = await pay('postAndPayWeek', ['postAndPayWeek'])
  return P.postAndPayWeek(page, slot, ownerName, Number(weekStartMs), opts || {})
}

/**
 * PAY-42: Payroll Processing → Outstanding → search the owner → "Outstanding · {name}" → the week's card ("W/S dd Mon")
 * → "View Time Card" → the notes button → "Timecard Notes — {name}". Returns { card, notes }.
 */
export async function processingNotes(page, slot, ownerName, designation, weekStartMs) {
  const P = await pay('processingNotes', ['openTile', 'btn', 'portalWith', 'squash', 'dayMonth', 'ymd', 'seen'])
  const start = Number(weekStartMs)
  const m = await openOutstanding(P, page, slot, ownerName, designation)
  if (!m) throw new Error(`${ownerName} isn't on Payroll Processing → Outstanding ("${(await P.seen(page)).slice(0, 160)}")`)
  const card = weekCard(P, m, start)
  if (!(await card.count())) throw new Error(`the week of ${P.ymd(start)} isn't in ${ownerName}'s Outstanding weeks ("${P.squash(await m.innerText()).slice(0, 200)}")`)
  const text = P.squash(await card.innerText()).slice(0, 200)
  await P.btn(card, /View Time Card/).click()
  await page.waitForTimeout(2_500)
  return { card: text, notes: await readNotes(P, page, page, ownerName) }
}

/**
 * PAY-43: Outstanding → tick the week → "Send 1 to Payroll Run" → "Send to Payroll Run" (#tc-override-reason, optional)
 * → "Send to Run" (no undo); then Payroll Run → the owner's row: its status and the drawer's notes.
 * Returns { before, said, status, notes }.
 */
export async function sendToRun(page, slot, ownerName, designation, weekStartMs, reason) {
  const P = await pay('sendToRun', ['openTile', 'btn', 'portalWith', 'squash', 'dayMonth', 'ymd', 'seen', 'toastsFor', 'runRowFor', 'statusOf'])
  const start = Number(weekStartMs)
  const m = await openOutstanding(P, page, slot, ownerName, designation)
  if (!m) throw new Error(`${ownerName} isn't on Payroll Processing → Outstanding ("${(await P.seen(page)).slice(0, 160)}")`)
  const card = weekCard(P, m, start)
  if (!(await card.count())) throw new Error(`the week of ${P.ymd(start)} isn't in ${ownerName}'s Outstanding weeks ("${P.squash(await m.innerText()).slice(0, 200)}")`)
  const before = P.squash(await card.innerText()).slice(0, 160)
  await card.getByRole('checkbox').first().check()
  await P.btn(m, /^\s*Send \d+ to Payroll Run\s*$/).click()
  const c = P.portalWith(page, 'Send to Payroll Run')
  await c.waitFor({ timeout: 10_000 })
  if (reason) await c.locator('#tc-override-reason').fill(String(reason)).catch(() => {})
  await P.btn(c, /^\s*(Send to Run|Sending\.\.\.)\s*$/).click()
  const said = (await P.toastsFor(page, 5_000)).join(' / ')
  const row = await P.runRowFor(page, slot, ownerName, start)
  const status = await P.statusOf(row)
  let notes = 'not on the Run'
  if (await row.count()) {
    const d = await openDrawer(P, page, slot, ownerName, start)
    notes = await readNotes(P, page, d, ownerName)
    await closeDrawer(page, d)
  }
  return { before, said: said || 'no message', status, notes }
}

/** Payroll Run → the owner's row → drawer → the notes button: the "Timecard Notes — {name}" text. */
export async function runNotes(page, slot, ownerName, weekStartMs) {
  const P = await pay('runNotes', ['runRowFor', 'portalWith', 'squash', 'ymd', 'seen'])
  const d = await openDrawer(P, page, slot, ownerName, Number(weekStartMs))
  const notes = await readNotes(P, page, d, ownerName)
  await closeDrawer(page, d)
  return { notes }
}
