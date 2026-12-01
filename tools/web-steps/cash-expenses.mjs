// Petty Cash Expenses web steps the iOS kit (ios-e2e/cash-expenses/web-steps.js) doesn't have, for the Android
// suite (tests/PettyCash*Test.java). They run as the web accountant (the QA Agents web login), with the web cash
// kit's own helpers (zillit_web/e2e/cash-expenses/pce.js), which the kit's web-steps.js — loaded first by run.mjs —
// already points at Account Hub Test.
//
// User, 21 Nov:
// - "If user1 already has an open float from an earlier run, the web closes / settles it as the precondition (as the
//   web SWEEP does) rather than skipping" → settleEarlierFloats.
// - Android has no Record Cash Return screen, so the cash return that closes the run's float is recorded on the web
//   (as the web kit's PCE-40 does) → recordFullReturn.
// - The sweep skips the crew user's pending kit top-ups and lists their open floats, as the web SWEEP does → sweep.
// User, 22 Nov (the tool's full spec, matched to web / iOS by scenario):
// - overrideFloat / overrideBatch: the Approval Queue's inline "Override" (PCApprovalPage.jsx).
// - floatCapOf / setFloatCap: Settings → Request Cap (ui/RequestCapSection.jsx), changed for the run, put back.
// - setCodingRequired / setCoordinators / putCoordinatorsBack: "Require Coordinator Coding" and the Department
//   Coordinator Designations rows (PCSettingsPage.jsx), changed for the run, put back as recorded.
// - setPayrollReimbursement: Reimbursement Settlement → "Reimburse out-of-pocket claims via Payroll".
// - paymentRouting: Out of Pocket → Payment Routing (OOPPaymentPage.jsx): BACS Payments or Payroll Additions.
// - topUpListed / partialTopUp: Petty Cash → Top-Ups (PCTopUpsPage.jsx).
import { approvalBatchRow, balanceIn, btn, calc, esc, FLOAT_STATUS, floatsText, openHub, portalWith, readSwitches, setSwitches, squash, toastsFor } from '../../../zillit_web/e2e/cash-expenses/pce.js'
import { markCollected, readyToCollect } from '../../../ios-e2e/cash-expenses/web-steps.js'

const RECORD = /^\s*(Record Cash Return|Recording…|Recording\.\.\.)\s*$/

/** One float on Active Floats (narrowed by its reference): its line, status pill and balance. */
async function floatState(page, ref) {
  const text = await floatsText(page, ref)
  const card = (text.match(new RegExp(`#\\s?${esc(ref)}(?!\\d)[\\s\\S]{0,600}`)) || [''])[0]
  const line = card.slice(0, 260)
  return { line: line.slice(0, 200), status: (line.match(FLOAT_STATUS) || [''])[0], balance: balanceIn(card) }
}

/** The open "Record Manual Cash Return" dialog: its text and any red message in it. */
async function returnDialogSays(m) {
  const text = squash(await m.innerText().catch(() => ''))
  return (text.match(/The return amount must be the full remaining balance of \D{0,3}[\d,]+\.\d{2}|Return amount [^.]*exceeds[^.]*|Enter a valid return amount[^.]*|[^.]*failed[^.]*/i) || [''])[0]
}

/**
 * "Record Manual Cash Return" for float `ref` (already narrowed on Active Floats): its own "Record Return" (Pending
 * Return), else the page's "Record Cash Return" with the float picked; reason "Float closing — full return" (the
 * default), today; `amounts` tried in turn. Returns what each try said.
 */
async function recordReturn(page, ref, amounts) {
  const own = btn(page, /^\s*Record Return\s*$/)
  if (await own.count()) await own.click()
  else {
    await btn(page, /^\s*Record Cash Return\s*$/).click()
  }
  const m = portalWith(page, 'Record Manual Cash Return')
  await m.waitFor({ timeout: 10_000 })
  const pick = m.locator('select').filter({ has: page.locator('option', { hasText: new RegExp(`#${esc(ref)}(?!\\d)`) }) }).first()
  if (await pick.count()) {
    const label = squash(await pick.locator('option').filter({ hasText: new RegExp(`#${esc(ref)}(?!\\d)`) }).first().innerText())
    await pick.selectOption({ label })
    await page.waitForTimeout(500)
  }
  const amount = m.getByPlaceholder(/0\.00$/).first()
  const said = []
  for (const a of amounts) {
    await calc(amount, a)
    await btn(m, RECORD).click()
    await page.waitForTimeout(1_200)
    const open = await m.isVisible().catch(() => false)
    if (open) said.push(`${Number(a).toFixed(2)} → ${(await returnDialogSays(m)) || 'dialog stayed open, no message'}`)
    else {
      said.push(`${Number(a).toFixed(2)} → ${(await toastsFor(page, 3_000)).join(' / ') || 'recorded'}`)
      break
    }
  }
  if (await m.isVisible().catch(() => false)) await btn(m, /^\s*Cancel\s*$/).click().catch(() => page.keyboard.press('Escape'))
  await page.waitForTimeout(2_000)
  return said
}

/** Closes one float on Active Floats, whatever its post-approval state; returns { ref, ok, said, now }. */
async function closeFloat(page, ref) {
  const did = []
  let s = await floatState(page, ref)
  if (!s.status) return { ref, ok: false, said: `#${ref} isn't on Active Floats`, now: '' }
  if (/Closed|Cancelled|Rejected/.test(s.status)) return { ref, ok: true, said: `already ${s.status}`, now: s.status }
  if (s.status === 'Awaiting Approval') return { ref, ok: false, said: 'awaiting approval: the web accountant can\'t close it (no reject / withdraw for A)', now: s.status }
  if (s.status === 'Approved') {
    const r = await readyToCollect(page, ref)
    did.push(`Ready to Collect: ${r.said}`)
    if (!r.ok) return { ref, ok: false, said: did.join(' · '), now: s.status }
    s = await floatState(page, ref)
  }
  if (s.status === 'Ready to Collect') {
    const r = await markCollected(page, ref)
    did.push(`Mark Collected: ${r.said}`)
    if (!r.ok) return { ref, ok: false, said: did.join(' · '), now: s.status }
    s = await floatState(page, ref)
  }
  if (/Collected|Active|Spending|Pending Return/.test(s.status) && s.balance > 0) {
    did.push(`full return of ${s.balance.toFixed(2)}: ${(await recordReturn(page, ref, [s.balance])).join(' · ')}`)
    s = await floatState(page, ref)
  }
  if (/Fully Spent|Spent|Collected|Active|Spending|Pending Return/.test(s.status) && !/Closed/.test(s.status)) {
    await floatsText(page, ref)
    const close = btn(page, /^\s*Close Float\s*$/)
    if (await close.count()) {
      await close.click()
      did.push(`Close Float: ${(await toastsFor(page, 3_000)).join(' / ') || 'clicked'}`)
      await page.waitForTimeout(1_500)
      s = await floatState(page, ref)
    }
  }
  return { ref, ok: /Closed/.test(s.status), said: did.join(' · ') || 'nothing offered', now: s.status || 'not listed' }
}

/** Top-Ups: skips the crew user's pending kit ("e2e") top-ups (the web SWEEP does the same). Returns what it skipped. */
async function skipKitTopUps(page, crewName) {
  const out = []
  for (let i = 0; i < 10; i += 1) {
    await openHub(page, 'a', 'petty-cash/top-ups')
    const skips = page.locator('button').filter({ hasText: /^\s*Skip\s*$/ })
    let done = false
    for (let k = 0; k < (await skips.count()); k += 1) {
      const card = skips.nth(k).locator(`xpath=ancestor::*[contains(normalize-space(.), "${crewName}")][1]`)
      const text = squash(await card.innerText().catch(() => ''))
      if (!/e2e/i.test(text)) continue
      await skips.nth(k).click()
      await page.waitForTimeout(2_000)
      out.push(text.slice(0, 90))
      done = true
      break
    }
    if (!done) break
  }
  return out
}

/** The crew user's floats Active Floats lists (searched by name): "#PC-0012 Collected" … */
async function crewFloats(page, crewName) {
  const text = await floatsText(page, crewName)
  return [...text.matchAll(new RegExp(`#\\s?([A-Z]+-\\d+)[\\s\\S]{0,160}?(${FLOAT_STATUS.source})`, 'g'))].map((x) => `#${x[1]} ${x[2]}`)
}

/**
 * Precondition (SEED): the crew user's floats left open by earlier runs (refs read from the crew's own Float Request
 * list on the device) are settled on the web — Approved → Ready to Collect → Collected; a held balance → a full cash
 * return ("Float closing — full return"); a spent float → Close Float — and their pending kit top-ups are skipped.
 * Returns { ok, skipped, floats: [{ ref, ok, said, now }] }.
 */
export async function settleEarlierFloats(page, refs, crew) {
  const skipped = await skipKitTopUps(page, crew.name)
  const floats = []
  for (const ref of refs || []) floats.push(await closeFloat(page, ref))
  return { ok: floats.every((f) => f.ok), skipped, floats }
}

/**
 * The cash return that closes the run's float once its closing batch is posted (iOS IPC-41 does it on the phone;
 * Android has no Record Cash Return): Active Floats → the float (Pending Return) → "Record Return" → a part amount
 * first (refused: the reason closes the float, so it must be the whole balance), then the whole balance.
 * Returns { ok, owed, part, said, line }.
 */
export async function recordFullReturn(page, ref) {
  const s = await floatState(page, ref)
  if (!/Pending Return/.test(s.status)) return { ok: false, owed: s.balance, part: '', said: `#${ref} reads "${s.status || 'not listed'}" on Active Floats, not Pending Return`, line: s.line }
  if (!(s.balance > 0)) return { ok: false, owed: s.balance, part: '', said: `#${ref} shows no balance to return: "${s.line}"`, line: s.line }
  const tries = await recordReturn(page, ref, s.balance > 1 ? [1, s.balance] : [s.balance])
  const after = await floatState(page, ref)
  return { ok: /Closed/.test(after.status), owed: s.balance, part: s.balance > 1 ? tries[0] : 'not tried (balance ≤ 1.00)', said: tries.join(' · '), line: after.line }
}

/** SWEEP: skip the crew user's pending kit top-ups; list the crew user's floats (they can't be deleted). */
export async function sweep(page, crew) {
  const skipped = await skipKitTopUps(page, crew.name)
  const floats = await crewFloats(page, crew.name)
  const open = floats.filter((f) => !/Closed|Cancelled|Rejected/.test(f))
  return { skipped, open, floats }
}

// ── Overrides (Approval Queue, inline "Override": an accountant with can_override who isn't the next approver) ──

/** Approval Queue → Float Requests → the float's row → "Override". { ok, said, row, now }. */
export async function overrideFloat(page, ref) {
  await openHub(page, 'a', 'approval-queue')
  await btn(page, /^\s*Float Requests/).click().catch(() => {})
  await page.waitForTimeout(1_500)
  const row = page.locator('[role="button"]').filter({ hasText: new RegExp(`#\\s?${esc(ref)}(?!\\d)`) }).last()
  if (!(await row.count())) return { ok: false, said: `#${ref} isn't in the web Approval Queue → Float Requests`, row: '', now: '' }
  const text = squash(await row.innerText().catch(() => '')).slice(0, 200)
  const override = btn(row, /^\s*(Override|Overriding\.\.\.)\s*$/)
  if (!(await override.count())) return { ok: false, said: `no "Override" for the web accountant on #${ref} (needs can_override + "Accountant Override — Float Requests"; row: "${text}")`, row: text, now: '' }
  await override.click()
  const said = (await toastsFor(page, 4_000)).join(' / ') || 'clicked'
  await page.waitForTimeout(2_000)
  const s = await floatState(page, ref)
  return { ok: /Approved/.test(s.status), said, row: text, now: s.status || 'not on Active Floats' }
}

/** Approval Queue → Receipt Batches & OOP → the batch's row → "Override". { ok, said, row }. */
export async function overrideBatch(page, ref) {
  const row = await approvalBatchRow(page, ref)
  if (!(await row.count())) return { ok: false, said: `#${ref} isn't in the web Approval Queue → Receipt Batches & OOP`, row: '' }
  const text = squash(await row.innerText().catch(() => '')).slice(0, 200)
  const override = btn(row, /^\s*(Override|Overriding\.\.\.)\s*$/)
  if (!(await override.count())) return { ok: false, said: `no "Override" for the web accountant on #${ref} (needs can_override + "Accountant Override — Receipt Batches"; row: "${text}")`, row: text }
  await override.click()
  const said = (await toastsFor(page, 4_000)).join(' / ') || 'clicked'
  await page.waitForTimeout(2_500)
  const still = await approvalBatchRow(page, ref)
  return { ok: !(await still.count()), said, row: text }
}

// ── Settings (PCSettingsPage.jsx) ─────────────────────────────────────────────────────────────────────

async function openSettings(page) {
  await openHub(page, 'a', 'settings')
  await page.getByText('Petty Cash Settings').first().waitFor({ timeout: 30_000 })
  await page.waitForTimeout(1_000)
}

async function capSection(page) {
  await openSettings(page)
  const section = page.locator('div.rounded-xl').filter({ has: page.locator('[id$="-max-amount"]') }).last()
  await section.waitFor({ timeout: 20_000 })
  return section
}

async function readCap(section) {
  const sw = section.getByRole('switch').first()
  const basisButtons = section.locator('.flex.flex-wrap.gap-2').first().locator('button')
  const weekly = /fdf2e2/.test((await basisButtons.nth(1).getAttribute('class').catch(() => '')) || '')
  const amount = Number(String(await section.locator('[id$="-max-amount"]').first().inputValue().catch(() => '0')).replace(/[^\d.]/g, '')) || 0
  const multInput = section.locator('[id$="-multiplier"]').first()
  const mult = (await multInput.count()) ? Number(String(await multInput.inputValue().catch(() => '1')).replace(/[^\d.]/g, '')) || 0 : null
  return { enabled: (await sw.getAttribute('aria-checked')) === 'true', basis: weekly ? 'weekly_salary' : 'max_amount', max_amount: amount, salary_multiplier: mult }
}

/** Settings → Request Cap as stored: { enabled, basis, max_amount, salary_multiplier }. */
export async function floatCapOf(page) {
  return readCap(await capSection(page))
}

/**
 * Settings → Request Cap ({ enabled, basis: 'max_amount' | 'weekly_salary', max_amount, salary_multiplier }) → Save.
 * The inputs take values only while the cap is on: it is switched on, filled, then off again when `enabled` is false.
 * { before, after, said }.
 */
export async function setFloatCap(page, wanted) {
  const section = await capSection(page)
  const before = await readCap(section)
  const sw = section.getByRole('switch').first()
  if ((await sw.getAttribute('aria-checked')) !== 'true') await sw.click()
  await page.waitForTimeout(300)
  const basisButtons = section.locator('.flex.flex-wrap.gap-2').first().locator('button')
  await basisButtons.nth(wanted.basis === 'weekly_salary' ? 1 : 0).click()
  await page.waitForTimeout(400)
  if (wanted.basis === 'weekly_salary') {
    const mult = section.locator('[id$="-multiplier"]').first()
    const cur = Number(String(await mult.inputValue().catch(() => '0')).replace(/[^\d.]/g, '')) || 0
    if (wanted.salary_multiplier != null) await calc(mult, wanted.salary_multiplier)
    else if (!cur) await calc(mult, 1)
  }
  if (wanted.max_amount != null) await calc(section.locator('[id$="-max-amount"]').first(), wanted.max_amount)
  if (!wanted.enabled) await sw.click()
  const save = section.locator('div.border-b').first().locator('button')
  let said = 'no change to save'
  if ((await save.count()) && !(await save.first().isDisabled().catch(() => true))) {
    await save.first().click()
    said = (await toastsFor(page, 3_000)).join(' / ') || 'saved'
  } else if (await save.count()) {
    said = `Save stayed disabled ("${(await save.first().getAttribute('title').catch(() => '')) || ''}")`
  }
  await page.waitForTimeout(1_000)
  return { before, after: await floatCapOf(page), said }
}

/** Settings → Approval & Override → "Require Coordinator Coding" on / off. { before, said, after }. */
export async function setCodingRequired(page, on) {
  await openSettings(page)
  const before = (await readSwitches(page))['Require Coordinator Coding']
  const said = await setSwitches(page, { 'Require Coordinator Coding': !!on })
  await openSettings(page)
  return { before, said, after: (await readSwitches(page))['Require Coordinator Coding'] }
}

async function coordSection(page) {
  await openSettings(page)
  const section = page.locator('div.rounded-xl').filter({ has: page.locator('h3').filter({ hasText: /Department Coordinator Designations/ }) }).last()
  await section.waitFor({ timeout: 20_000 })
  return section
}

const coordRows = (section) => section.locator('div[class*="grid-cols-[1.2fr_1.4fr_100px_100px_80px]"]').filter({ has: section.page().getByRole('switch') })

async function coordRowOf(section, dept) {
  const rows = coordRows(section)
  for (let i = 0; i < (await rows.count()); i += 1) {
    const deptText = squash(await rows.nth(i).locator('button').first().innerText().catch(() => ''))
    if (deptText.toLowerCase() === String(dept).toLowerCase()) return rows.nth(i)
  }
  return null
}

async function readCoordRow(row) {
  const names = (await row.locator('button').nth(1).locator('div.text-xs').allInnerTexts().catch(() => [])).map(squash).filter(Boolean)
  const designations = (await row.locator('button').nth(1).locator('div.text-\\[11px\\]').allInnerTexts().catch(() => [])).map(squash)
  return {
    users: names.map((name, i) => ({ name, designation: designations[i] || '' })),
    coding: (await row.getByRole('switch').first().getAttribute('aria-checked')) === 'true',
  }
}

/** The open coordinator picker: exactly the wanted users ({ name, designation }) selected, then Done. */
async function pickInModal(page, wanted) {
  const m = page.locator('.ah-portal').filter({ visible: true }).last()
  await m.waitFor({ timeout: 10_000 })
  const items = m.locator('div.overflow-y-auto button')
  for (let i = 0; i < (await items.count()); i += 1) {
    const item = items.nth(i)
    const text = squash(await item.innerText().catch(() => '')).toLowerCase()
    const on = /fdf8ee/.test((await item.getAttribute('class')) || '')
    const want = wanted.some((w) => text.includes(String(w.name).toLowerCase()) && (!w.designation || text.includes(String(w.designation).toLowerCase())))
    if (on !== want) await item.click()
  }
  await m.locator('button').filter({ hasText: /^\s*Done\s*$/ }).last().click()
  await m.waitFor({ state: 'hidden', timeout: 8_000 }).catch(() => {})
}

async function saveCoords(page, section) {
  const save = section.locator('button').filter({ hasText: /^\s*(Save|Saving\.\.\.)\s*$/ }).first()
  if (!(await save.count())) return 'nothing to save'
  await save.click()
  return (await toastsFor(page, 3_000)).join(' / ') || 'saved'
}

/**
 * Department Coordinator Designations: the department's row with exactly these users and "Coding Required" on (added
 * when missing). { before: { existed, users, coding }, after, said, missing } — `before` is what putCoordinatorsBack takes.
 */
export async function setCoordinators(page, dept, users, coding = true) {
  let section = await coordSection(page)
  let row = await coordRowOf(section, dept)
  const before = row ? { existed: true, ...(await readCoordRow(row)) } : { existed: false, users: [], coding: false }
  if (!row) {
    await section.locator('button').filter({ hasText: /Add Coordinator/ }).last().click()
    await page.waitForTimeout(500)
    row = coordRows(section).last()
    await row.locator('button').first().click()
    const m = page.locator('.ah-portal').filter({ visible: true }).last()
    await m.waitFor({ timeout: 10_000 })
    await m.getByPlaceholder('Search departments...').fill(dept).catch(() => {})
    await page.waitForTimeout(500)
    await m.locator('div.overflow-y-auto button').filter({ hasText: new RegExp(`^\\s*${esc(dept)}\\s*$`, 'i') }).first().click()
    await m.locator('button').filter({ hasText: /^\s*Done\s*$/ }).last().click()
    await page.waitForTimeout(500)
  }
  await row.locator('button').nth(1).click()
  await pickInModal(page, users)
  const sw = row.getByRole('switch').first()
  if (((await sw.getAttribute('aria-checked')) === 'true') !== !!coding) await sw.click()
  const said = await saveCoords(page, section)
  section = await coordSection(page)
  const now = await coordRowOf(section, dept)
  const after = now ? await readCoordRow(now) : null
  // The picker lists only the department's own users.
  const missing = users.filter((u) => !(after?.users || []).some((a) => a.name.toLowerCase() === String(u.name).toLowerCase())).map((u) => u.name)
  return { before, after, said, missing }
}

/** Puts the department's coordinator row back as setCoordinators found it (removed when it didn't exist). */
export async function putCoordinatorsBack(page, dept, before) {
  const section = await coordSection(page)
  const row = await coordRowOf(section, dept)
  if (!row) return before?.existed ? `${dept}'s coordinator row is gone — NOT put back` : 'already gone'
  if (!before?.existed) {
    await row.locator('button').filter({ hasText: /^\s*Remove\s*$/ }).last().click()
    return `row removed: ${await saveCoords(page, section)}`
  }
  await row.locator('button').nth(1).click()
  await pickInModal(page, before.users || [])
  const sw = row.getByRole('switch').first()
  if (((await sw.getAttribute('aria-checked')) === 'true') !== !!before.coding) await sw.click()
  return `row put back: ${await saveCoords(page, section)}`
}

/** Reimbursement Settlement → "Reimburse out-of-pocket claims via Payroll" on / off → Save. { before, said, after }. */
export async function setPayrollReimbursement(page, on) {
  const find = async () => {
    await openSettings(page)
    const section = page.locator('div.rounded-xl').filter({ has: page.locator('h3').filter({ hasText: /Reimbursement Settlement/ }) }).last()
    await section.waitFor({ timeout: 20_000 })
    return section
  }
  let section = await find()
  const sw = section.getByRole('switch').first()
  const before = (await sw.getAttribute('aria-checked')) === 'true'
  let said = 'already as wanted'
  if (before !== !!on) {
    await sw.click()
    await page.waitForTimeout(300)
    const save = section.locator('button').filter({ hasText: /^\s*(Save|Saving\.\.\.)\s*$/ }).first()
    if (await save.count()) {
      await save.click()
      said = (await toastsFor(page, 3_000)).join(' / ') || 'saved'
    } else said = 'no Save shown'
  }
  section = await find()
  return { before, said, after: (await section.getByRole('switch').first().getAttribute('aria-checked')) === 'true' }
}

// ── Payment Routing (OOPPaymentPage.jsx) ──────────────────────────────────────────────────────────────

/** Out of Pocket → Payment Routing: where the batch is listed. { section: 'bacs' | 'payroll' | '', line }. */
export async function paymentRouting(page, ref) {
  await openHub(page, 'a', 'out-of-pocket/payment')
  await page.waitForTimeout(1_500)
  const text = squash(await page.locator('body').innerText().catch(() => ''))
  const iB = text.indexOf('BACS Payments')
  const iP = text.indexOf('Payroll Additions')
  const m = new RegExp(`${esc(ref)}(?!\\d)`).exec(text)
  if (!m) return { section: '', line: `#${ref} isn't on Payment Routing (BACS ${iB >= 0 ? 'shown' : 'missing'}, Payroll ${iP >= 0 ? 'shown' : 'missing'})` }
  const at = m.index
  // The BACS panel comes before the Payroll panel in the page.
  const section = iP >= 0 && at > iP ? 'payroll' : iB >= 0 && at > iB ? 'bacs' : ''
  return { section, line: text.slice(Math.max(0, at - 80), at + 120) }
}

// ── Top-Ups (PCTopUpsPage.jsx) ────────────────────────────────────────────────────────────────────────

const amountText = (n) => new RegExp(`(?<![\\d.])${Number(n).toFixed(2).replace('.', '\\.')}(?!\\d)`)

/**
 * The crew user's pending top-up card of `amount` on Top-Ups, or null. A card is the widest element around one
 * "Mark topped up" button that holds no other one (24 Nov r10, APC-54: the old lookup took the nearest ancestor naming
 * the crew user, which was the whole list, so its first "Mark topped up", another user's £10.00, was the one clicked).
 */
async function topUpCardOf(page, amount, crewName, floatRef = '') {
  await openHub(page, 'a', 'petty-cash/top-ups')
  await page.waitForTimeout(1_500)
  const buttons = page.locator('button').filter({ hasText: /^\s*Mark topped up\s*$/ })
  const n = await buttons.count()
  for (let i = 0; i < n; i += 1) {
    const text = squash(await buttons.nth(i).evaluate((b, tag) => {
      const isMark = (x) => /^\s*Mark topped up\s*$/.test(x.textContent || '')
      let el = b
      while (el.parentElement && [...el.parentElement.querySelectorAll('button')].filter(isMark).length === 1) el = el.parentElement
      el.setAttribute('data-e2e-topup', tag)
      return el.innerText || ''
    }, String(i)).catch(() => ''))
    // With `floatRef`, only that float's top-up (24 Nov r13, APC-54: an earlier run's £14.50 on #PC-0029 was marked instead of
    // this run's on #PC-0030).
    const refOk = !floatRef || new RegExp(`#\\s?${String(floatRef).replace(/^#/, '')}(?!\\d)`).test(text)
    if (text.includes(crewName) && amountText(amount).test(text) && refOk) return page.locator(`[data-e2e-topup="${i}"]`).first()
  }
  return null
}

/** Top-Ups → the crew user's own pending top-up of `amount` → "Mark topped up" / "Skip". { ok, said }. */
export async function settleTopUp(page, amount, how, crewName, floatRef = '') {
  const card = await topUpCardOf(page, amount, crewName, floatRef)
  if (!card) return { ok: false, said: `${crewName}'s ${Number(amount).toFixed(2)} top-up is not on Top-Ups` }
  await card.locator('button').filter({ hasText: how === 'skip' ? /^\s*(Skip|Skipping\.\.\.)\s*$/ : /^\s*(Mark topped up|Completing\.\.\.)\s*$/ }).first().click()
  const ask = page.locator('.ah-portal').filter({ visible: true }).filter({ hasText: /Skip top-up|Mark as topped up|Confirm top-up|Are you sure/i }).last()
  if (await ask.isVisible({ timeout: 1_500 }).catch(() => false)) {
    await ask.locator('button').filter({ hasText: /^\s*(Skip|Mark topped up|Confirm|Yes)\b/i }).last().click().catch(() => {})
  }
  const limit = squash(await portalWith(page, 'Top-up exceeds float limit').innerText({ timeout: 2_000 }).catch(() => ''))
  if (limit) await btn(portalWith(page, 'Top-up exceeds float limit'), 'Close').click().catch(() => {})
  const said = (await toastsFor(page, 3_000)).join(' / ')
  // 24 Nov r11: "saved", then the card was still on Pending 2 s later. The list is read again (fresh page) for up to ~20 s.
  let still = null
  for (let i = 0; i < 5; i += 1) {
    await page.waitForTimeout(i ? 4_000 : 2_000)
    still = await topUpCardOf(page, amount, crewName, floatRef)
    if (!still) break
  }
  const left = still ? squash(await still.innerText().catch(() => '')).slice(0, 200) : ''
  return { ok: !limit && !still, said: limit ? `refused: "${limit.slice(0, 160)}"` : `${said || 'no message'}; ${still ? `still pending after ~20 s: "${left}"` : 'done'}` }
}

/** Whether Top-Ups lists the crew user's pending top-up of this amount. { listed, text }. */
export async function topUpListed(page, amount, crewName, floatRef = '') {
  const card = await topUpCardOf(page, amount, crewName, floatRef)
  return { listed: !!card, text: card ? squash(await card.innerText().catch(() => '')).slice(0, 240) : '' }
}

/**
 * Top-Ups → the crew user's pending top-up of `amount` → "Partial top-up" → "Partial Top-Up": Submit waits for the
 * note; `fits` + the note → "Submit Partial Top-Up". { ok, offNoNote, said, after }.
 */
export async function partialTopUp(page, amount, fits, note, crewName) {
  const card = await topUpCardOf(page, amount, crewName)
  if (!card) return { ok: false, offNoNote: null, said: `${crewName}'s ${Number(amount).toFixed(2)} top-up is not on Top-Ups`, after: '' }
  await card.locator('button').filter({ hasText: /Partial top-up/ }).first().click()
  const m = page.locator('div').filter({ has: page.locator('h3').filter({ hasText: /^\s*Partial Top-Up\s*$/ }) })
    .filter({ has: page.locator('button').filter({ hasText: /Submit Partial Top-Up/ }) }).last()
  await m.waitFor({ timeout: 10_000 })
  const submit = m.locator('button').filter({ hasText: /^\s*(Submit Partial Top-Up|Submitting.*)\s*$/ }).first()
  const amountBox = m.getByPlaceholder('0.00').first()
  await amountBox.fill(String(fits))
  const offNoNote = await submit.isDisabled().catch(() => false)
  await m.getByPlaceholder('Reason for partial top-up...').fill(note)
  await submit.click()
  const said = (await toastsFor(page, 4_000)).join(' / ') || 'submitted'
  await page.waitForTimeout(2_000)
  const still = await topUpCardOf(page, amount, crewName)
  return { ok: !still, offNoNote, said, after: still ? 'still pending' : 'left the pending list' }
}
