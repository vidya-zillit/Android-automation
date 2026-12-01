// Production Expense Cards web steps for the Android suite (ExpenseCardsTest) that the iOS kit's
// ios-e2e/card-expenses/web-steps.js doesn't have. Every other web step the suite runs comes from that
// file (ensureViewing, setKitSettings, setCardLevels, holderCards, suspendActive, matchReceipt,
// inApprovalQueue, postReceipt). These are built from the web card kit's own helpers
// (zillit_web/e2e/card-expenses/ce.js), the same ones the iOS steps wrap. run.mjs loads the iOS kit's
// web-steps.js first, which points the web helpers at Account Hub Test.
//
// - ensureViewingOf: Viewing for a user who may be a project admin (no grid row → full rights, left alone).
// - reviewRequestFor: the iOS reviewRequest, but on the holder's Requested card of this run's limit.
// - reactivateCard: Card Register → the holder's Suspended card → Reactivate (web kit CE-07 / SWEEP).
// - importStatementAndroid: the iOS importStatement, with the Android run's names ("E2E ANDROID <run>").
// - submitToCrewPortals: on the import's result screen, tick only these lines → "Submit N to Crew Portals"
//   (web kit CE-31, which does it inline right after the import: the result screen is gone once left).
// - activateCard / assignPhysical / suspendCard / requestCardFor: Card Register actions on a given card.
// - requestCapOf / setRequestCap: Settings → the card Request Cap (ui/RequestCapSection.jsx).
// - setCodingRequired / setCoordinators / putCoordinatorsBack: Settings → "Require Coordinator Coding" and
//   the Department Coordinator Designations rows (cardExpenses/pages/SettingsPage.jsx).
// - topUpTask / partialTopUp: Top-Up To Do (web kit e1-topups CE-20 / CE-22).
//
// User rule (22 Nov): the BS control code is required when a card is ACTIVATED, not when it is submitted for
// approval (the web app does the reverse). So the review / request steps submit without one and the activation
// step expects to be asked for one; when the app refuses or doesn't ask, the step says so in `soft` (the case
// FAILS on it) and fills the code so the chain carries on.
import { join } from 'node:path'
import { mkdirSync } from 'node:fs'
import {
  calc,
  esc,
  field,
  KIT_BS_CODES,
  pickKitBs,
  readSwitches,
  setSwitches,
  headerButton,
  openHub,
  pickOption,
  portalWith,
  readToolRights,
  reviewCard,
  setToolRight,
  squash,
  statementText,
  tileStatus,
  toastsFor,
  TOOL,
  writeStatement,
} from '../../../zillit_web/e2e/card-expenses/ce.js'

const SEARCH = 'Search cards by holder, department, last 4, BS code...'
/** The last four digits a Card Register tile shows ("•••• 1111"), or ''. */
const last4Of = (text) => ((String(text).match(/(?:[•*·]\s*){2,}(\d{4})(?!\d)/) || [])[1] || '')
const limitRe = (n) => new RegExp(`(?<![\\d.,])${Number(n).toLocaleString('en-GB', { maximumFractionDigits: 0 }).replace(/,/g, ',?')}(?:\\.00)?(?![\\d,])`)

/** Card Register searched for the holder: [{ tile, text, status, last4 }]. */
async function tiles(page, holder) {
  await openHub(page, 'a', 'cards')
  await page.getByPlaceholder(SEARCH).fill(holder)
  await page.waitForTimeout(1_500)
  const loc = page.locator('div[role="button"]').filter({ hasText: new RegExp(esc(holder), 'i') })
  const out = []
  for (let i = 0; i < (await loc.count()); i += 1) {
    const text = squash(await loc.nth(i).innerText().catch(() => ''))
    out.push({ tile: loc.nth(i), text, status: tileStatus(text), last4: last4Of(text) })
  }
  return out
}

async function openTile(page, card) {
  await card.tile.click()
  await page.getByRole('button', { name: 'Back to cards' }).waitFor({ timeout: 30_000 })
  await page.waitForTimeout(1_500)
}

/** The holder's cards on Card Register: [{ text, status, last4 }]. */
export async function cardsOf(page, holder) {
  return (await tiles(page, holder)).map(({ text, status, last4 }) => ({ text: text.slice(0, 200), status, last4 }))
}

/**
 * The user's Production Expense Cards rights; gives Viewing when missing. A project admin has no row in the
 * Permission grid (full rights): then nothing is set and before/after are null.
 */
export async function ensureViewingOf(page, who) {
  let before
  try {
    before = await readToolRights(page, who, TOOL)
  } catch (e) {
    return { before: null, after: null, said: `no Permission-grid row for ${who.name} (${String(e?.message || e).split('\n')[0].slice(0, 140)}) — a project admin has every right` }
  }
  if (!before.Viewing) await setToolRight(page, who, 'Viewing', true, TOOL)
  const after = await readToolRights(page, who, TOOL)
  return { before, after, said: before.Viewing ? 'had Viewing' : 'Viewing given' }
}

/**
 * Clicks a dialog button. Why (24 Nov, web 10.0.8): "Submit for Approval" in "Edit Card Details" was visible, enabled and
 * stable, but Playwright's click kept "scrolling" for 30 s. The modal body is its own scroll container, or the footer is
 * sticky. Tried in order, the first that doesn't throw is kept:
 * (1) scrolled into view, then a normal click;
 * (2) a forced click;
 * (3) the DOM click, which submits its form as a user's click does.
 * Returns which one it was. Callers check the effect (the dialog closed, the toast, the new state), so a click that
 * changed nothing still fails.
 */
/**
 * The web kit's closeOpenPicker (ce.js, 24 Nov): a picker's list (an .ah-portal dropdown, max-h-64) left open over the
 * dialog swallows clicks on its buttons, here "Submit for Approval" after the Card Provider pick. Closed by clicking the
 * dialog's title.
 */
async function closeOpenPicker(page, modal, title) {
  const drop = page.locator('.ah-portal[class*="max-h-64"]').filter({ visible: true })
  if (!(await drop.count().catch(() => 0))) return
  await modal.getByText(title, { exact: true }).first().click().catch(() => {})
  await page.waitForTimeout(400)
}

async function press(button) {
  try {
    await button.scrollIntoViewIfNeeded({ timeout: 5_000 })
    await button.click({ timeout: 5_000 })
    return 'click'
  } catch {}
  try {
    await button.click({ force: true, timeout: 5_000 })
    return 'forced click'
  } catch {}
  await button.evaluate((el) => el.click())
  return 'DOM click'
}

/**
 * Card Register → the holder's Requested card (the one showing `limit` when there are several) → Review →
 * provider, the limit, NO BS control code (user rule) → Submit for Approval. When the app refuses that, `soft`
 * says what it showed and the kit's free BS code is filled (web kit reviewCard) so the card still goes on.
 * { ok, said, soft }.
 */
export async function reviewRequestFor(page, holder, limit) {
  const requested = (await tiles(page, holder)).filter((c) => /Requested/i.test(c.status))
  const card = requested.find((c) => limitRe(limit).test(c.text)) || requested[0]
  if (!card) return { ok: false, said: `${holder} has no Requested card on Card Register`, soft: [] }
  const picked = requested.length > 1 ? ` (picked "${card.text.slice(0, 80)}" of ${requested.length} Requested)` : ''
  await openTile(page, card)
  await headerButton(page, 'Review').click()
  const modal = portalWith(page, 'Edit Card Details')
  await modal.waitFor({ timeout: 15_000 })
  const noProviders = await modal.getByText(/No card providers configured/).count()
  const provider = noProviders ? '' : await pickOption(page, field(modal, 'Card Provider').getByRole('combobox'))
  await calc(field(modal, 'Proposed Limit').locator('input').first(), limit)
  const bsField = field(modal, 'BS Control Code')
  const bsInput = bsField.locator('input').first()
  if (squash(await bsInput.inputValue().catch(() => ''))) await bsField.getByRole('button', { name: 'Clear selection' }).first().click().catch(() => {})
  const submit = modal.locator('button').filter({ hasText: /^\s*(Submit for Approval|Saving…|Saving\.\.\.)\s*$/ })
  const disabled = await submit.isDisabled().catch(() => false)
  let said = []
  let closed = false
  if (!disabled) {
    await closeOpenPicker(page, modal, 'Edit Card Details')
    await press(submit)
    said = await toastsFor(page, 3_000)
    closed = await modal.waitFor({ state: 'hidden', timeout: 8_000 }).then(() => true, () => false)
  }
  if (closed) return { ok: true, said: `submitted with no BS code, provider "${provider || 'none'}"${said.length ? `: ${said.join(' / ')}` : ''}${picked}`, soft: [] }
  const native = await bsInput.evaluate((el) => el.validationMessage || '').catch(() => '')
  const seen = disabled ? 'Submit for Approval stayed disabled' : `Submit for Approval was refused ("${[...said, native].filter(Boolean).join(' / ') || 'no message'}")`
  const soft = [`Edit Card Details without a BS control code: ${seen} — user rule: the BS code is asked at activation, not here`]
  const r = await fillFreeBs(page, modal, bsField, bsInput)
  return { ok: r.closed, said: `${soft[0]}; then with BS "${r.code || 'none'}" (workaround for the AEC-06 finding, so the chain goes on): ${r.said.join(' / ') || 'saved'}${picked}`, soft }
}

/**
 * The workaround's BS code, fast and repeatable (25 Nov ~02:35): the web kit's reviewCard re-tried "no BS code" and then
 * its ten codes 1190–1199, waiting 12 s on each one already assigned (184 s for AEC-06's review: past the 3-min stall
 * watchdog), and those ten run out after a few runs since every activated card keeps its code. Android uses its own
 * range from 1700 ("e2e Android Card Control <code>", added to the Chart of Accounts by the picker when missing),
 * starting at the next code the last run didn't use (kit state android-card-expenses/bs-next.json). { code, said, closed }.
 */
async function fillFreeBs(page, modal, bsField, bsInput) {
  const { readFileSync, writeFileSync } = await import('node:fs')
  const { homedir } = await import('node:os')
  const dir = join(homedir(), 'Downloads', 'zillit-e2e', 'android-card-expenses')
  const file = join(dir, 'bs-next.json')
  let start = 1700
  try {
    start = Math.max(1700, Number(JSON.parse(readFileSync(file, 'utf8')).next) || 1700)
  } catch {}
  const submit = modal.locator('button').filter({ hasText: /^\s*(Submit for Approval|Saving…|Saving\.\.\.)\s*$/ })
  let said = []
  for (let n = start; n < start + 8; n++) {
    const bs = { code: String(n), name: `e2e Android Card Control ${n}` }
    if (squash(await bsInput.inputValue().catch(() => ''))) await bsField.getByRole('button', { name: 'Clear selection' }).first().click().catch(() => {})
    if (!(await pickKitBs(page, bsInput, bs))) {
      said = [`BS ${bs.code} not offered by the picker`]
      continue
    }
    await closeOpenPicker(page, modal, 'Edit Card Details')
    await press(submit)
    said = await toastsFor(page, 3_000)
    const taken = /already assigned to another card/i.test(said.join(' '))
    const closed = !taken && (await modal.waitFor({ state: 'hidden', timeout: 8_000 }).then(() => true, () => false))
    if (closed || !taken) {
      try {
        mkdirSync(dir, { recursive: true })
        writeFileSync(file, JSON.stringify({ next: n + 1, last: bs.code, at: new Date().toISOString() }))
      } catch {}
      return { code: bs.code, said, closed }
    }
  }
  try {
    mkdirSync(dir, { recursive: true })
    writeFileSync(file, JSON.stringify({ next: start + 8, at: new Date().toISOString() }))
  } catch {}
  return { code: '', said: [`no free BS code in ${start}–${start + 7}`, ...said], closed: false }
}

/**
 * Card Register → the holder's Suspended card (ending `last4` when given) → Reactivate. { ok, said, last4, status }.
 * `ok` is false (with the reason) when there is no such card or it isn't Active afterwards.
 */
export async function reactivateCard(page, holder, last4 = '') {
  const suspended = (await tiles(page, holder)).filter((c) => /Suspended/i.test(c.status))
  const card = suspended.find((c) => !last4 || c.last4 === last4 || c.text.includes(last4))
  if (!card) return { ok: false, none: true, said: `${holder} has no Suspended card${last4 ? ` ending ${last4}` : ''} on Card Register`, last4: '', status: '' }
  const four = card.last4 || last4
  await openTile(page, card)
  const btn = headerButton(page, 'Reactivate')
  if (!(await btn.count())) return { ok: false, said: `no "Reactivate" on ${holder}'s card "${card.text.slice(0, 80)}"`, last4: four, status: card.status }
  await btn.click()
  // Some builds ask first; the web kit's run (20 Nov) saw none.
  const confirm = portalWith(page, 'Reactivate')
  if (await confirm.locator('button').filter({ hasText: /^\s*Reactivate\s*$/ }).count().catch(() => 0)) {
    await confirm.locator('button').filter({ hasText: /^\s*Reactivate\s*$/ }).last().click().catch(() => {})
  }
  const said = (await toastsFor(page, 3_000)).join(' / ')
  await page.waitForTimeout(1_500)
  const now = (await tiles(page, holder)).find((c) => (four && (c.last4 === four || c.text.includes(four))))
  const status = now?.status || ''
  return { ok: /active/i.test(status) && !/inactive/i.test(status), said: `${said || 'no message'}; card ••••${four} now "${status || 'not found'}"`, last4: four, status }
}

/**
 * Import Statement: a statement in the user's sample format with these lines ({ date, shop, total, last4 }),
 * written into `dir`. Merchants read "<SHOP> E2E ANDROID <run>"; `part` keeps a run's second statement's file and
 * references apart. Returns { file, banner }.
 */
export async function importStatementAndroid(page, dir, run, lines, currency = 'EUR', part = '') {
  mkdirSync(dir, { recursive: true })
  const tag = `android ${run}`
  const p = part ? `-${String(part).toUpperCase()}` : ''
  const file = writeStatement(
    join(dir, `e2e android card statement ${run}${p}.csv`),
    lines.map((l, i) => ({ date: l.date, desc: statementText(l.shop, tag), amount: Number(l.total), card: String(l.last4), ref: `E2E-ANDROID-${run}${p}-${i + 1}` })),
    { currency },
  )
  await openHub(page, 'a', 'import')
  await page.locator('input[type="file"][accept*=".csv"]').first().setInputFiles(file)
  const modal = portalWith(page, 'Import statement')
  await modal.waitFor({ timeout: 15_000 })
  await pickOption(page, field(modal, 'Currency').getByRole('combobox').or(modal.getByRole('combobox')).first(), currency).catch(() => '')
  await press(modal.locator('button').filter({ hasText: /^\s*(Import statement|Importing…)\s*$/ }).last())
  const banner = await page
    .getByText(/transactions? imported successfully/)
    .first()
    .waitFor({ timeout: 90_000 })
    .then(async () => squash(await page.getByText(/transactions? imported successfully/).first().innerText()), () => '')
  return { file, banner: banner || (await toastsFor(page, 3_000)).join(' / ') }
}

/**
 * Right after importStatementAndroid, on its result screen: ticks only the lines of these shops ("<SHOP> E2E ANDROID
 * <run>") → "Submit N to Crew Portals" → the "Submitted to Crew Portals" panel (web kit CE-31). { ok, said, ticked }.
 */
export async function submitToCrewPortals(page, run, shops) {
  const want = shops.map((shop) => new RegExp(esc(statementText(shop, `android ${run}`)), 'i'))
  let ticked = 0
  for (const box of await page.getByRole('checkbox', { name: /^Select transaction from / }).all()) {
    const name = (await box.getAttribute('aria-label')) || ''
    const on = want.some((re) => re.test(name))
    if ((await box.isChecked()) !== on) await box.click()
    if (on) ticked += 1
  }
  if (!ticked) return { ok: false, said: `no line of ${shops.join(', ')} on the import result to tick`, ticked }
  await page.locator('button').filter({ hasText: /^\s*Submit \d+ to Crew Portals\s*$/ }).first().click()
  await page.getByText('Submitted to Crew Portals').first().waitFor({ timeout: 30_000 }).catch(() => {})
  const sent = squash(await page.getByText('Submitted to Crew Portals').first().locator('xpath=ancestor::*[contains(., "Skipped")][1]').innerText().catch(() => ''))
  const said = sent || (await toastsFor(page, 3_000)).join(' / ')
  return { ok: /Submitted/i.test(sent), said: said.slice(0, 300) || 'no "Submitted to Crew Portals" panel', ticked }
}

// ── Card Register actions on one card ────────────────────────────────────────────────────────────────

const onCard = (four) => (c) => four && (c.last4 === four || c.text.includes(four))

/**
 * Card Register → the holder's approved card → Activate & Assign Card Number → Digital / Physical → the number.
 * User rule: the dialog should ask for the BS control code; when it doesn't, `soft` says so (the card keeps the code
 * given at review). { ok, said, soft, status }.
 */
export async function activateCard(page, holder, number, type = 'digital') {
  const card = (await tiles(page, holder)).find((c) => /In-Progress|Override|Approved/i.test(c.status))
  if (!card) return { ok: false, said: `${holder} has no approved card to activate`, soft: [], status: '' }
  await openTile(page, card)
  await headerButton(page, 'Activate & Assign Card Number').click()
  const m = portalWith(page, 'Card Type')
  await m.waitFor({ timeout: 15_000 })
  const soft = []
  if (await m.getByText(/BS Control/i).count()) {
    const bsInput = field(m, 'BS Control Code').locator('input').first()
    if (!squash(await bsInput.inputValue().catch(() => ''))) {
      for (const bs of KIT_BS_CODES) if (await pickKitBs(page, bsInput, bs)) break
    }
  } else {
    soft.push('the Activate dialog asks for no BS control code — user rule: it is asked at activation (the card keeps the one given at review)')
  }
  await press(m.locator('button').filter({ hasText: type === 'physical' ? /^\s*Physical Card\s*$/ : /^\s*Digital Card\s*$/ }).first())
  await m.getByPlaceholder('0000 0000 0000 0000').fill(number)
  const combo = m.getByRole('combobox')
  if (await combo.count()) await pickOption(page, combo.first()).catch(() => '')
  await press(m.locator('button').filter({ hasText: /^\s*(Activate (Digital|Physical) Card|Activating\.\.\.)\s*$/ }).first())
  await page.waitForTimeout(3_000)
  const said = (await toastsFor(page, 2_000)).join(' / ')
  const now = (await tiles(page, holder)).find(onCard(number.slice(-4)))
  const status = now?.status || ''
  return { ok: /active/i.test(status), said: `${type} ${number.slice(-4)}: ${said || 'no message'}; card now "${status || 'not found'}"`, soft, status }
}

/** Card Register → the holder's digital card ending `last4` → Assign Physical Card → the number. { ok, said, status }. */
export async function assignPhysical(page, holder, last4, number) {
  const card = (await tiles(page, holder)).find(onCard(last4))
  if (!card) return { ok: false, said: `${holder}'s card ••••${last4} is not on Card Register`, status: '' }
  let btn = card.tile.locator('button').filter({ hasText: /Assign Physical Card/ }).first()
  if (!(await btn.count())) {
    await openTile(page, card)
    btn = page.locator('button').filter({ hasText: /^\s*Assign Physical Card\s*$/ }).first()
  }
  if (!(await btn.count())) return { ok: false, said: `no "Assign Physical Card" for ••••${last4} ("${card.text.slice(0, 80)}")`, status: card.status }
  await btn.click()
  const m = portalWith(page, 'Assign Physical Card')
  await m.waitFor({ timeout: 15_000 })
  await m.getByPlaceholder('0000 0000 0000 0000').fill(number)
  await press(m.locator('button').filter({ hasText: /^\s*(Assign Physical Card|Assigning\.\.\.)\s*$/ }).last())
  await page.waitForTimeout(3_000)
  const said = (await toastsFor(page, 2_000)).join(' / ')
  const now = (await tiles(page, holder)).find((c) => onCard(number.slice(-4))(c) || onCard(last4)(c))
  return { ok: !!now && /active/i.test(now.status) && !(await m.isVisible().catch(() => false)), said: `${said || 'no message'}; card now "${now?.text.slice(0, 90) || 'not found'}"`, status: now?.status || '' }
}

/** Card Register → the holder's active card ending `last4` → Suspend. { ok, said, status }. */
export async function suspendCard(page, holder, last4) {
  const card = (await tiles(page, holder)).find((c) => onCard(last4)(c) && /active/i.test(c.status))
  if (!card) return { ok: false, said: `${holder} has no active card ending ${last4} on Card Register`, status: '' }
  await openTile(page, card)
  await headerButton(page, 'Suspend').click()
  await page.waitForTimeout(3_000)
  const said = (await toastsFor(page, 2_000)).join(' / ')
  const now = (await tiles(page, holder)).find(onCard(last4))
  return { ok: /Suspended/i.test(now?.status || ''), said: `${said || 'no message'}; card now "${now?.status || 'not found'}"`, status: now?.status || '' }
}

/**
 * Card Register → the holder's open request of `limit` that this web login made (its "Delete card request" icon) →
 * "Delete Card?" → Delete. For a web request an earlier run left (AEC-27, 25 Nov: run 7's €607 request blocked every later
 * "Request New Card" for the holder; only its requester may delete it, so user1's phone SWEEP can't).
 * { ok, said }; ok = it is gone (also when it was already gone).
 */
export async function deleteWebRequest(page, holder, limit) {
  const find = async () => {
    await openHub(page, 'a', 'cards')
    await page.getByPlaceholder(SEARCH).fill(holder)
    await page.waitForTimeout(1_500)
    const all = page.locator('div[role="button"]').filter({ hasText: new RegExp(esc(holder), 'i') }).filter({ hasText: /Requested|Pending/i })
    const out = []
    for (let i = 0; i < (await all.count()); i += 1) {
      const t = squash(await all.nth(i).innerText().catch(() => ''))
      if (limitRe(limit).test(t)) out.push({ tile: all.nth(i), text: t })
    }
    return out
  }
  const before = await find()
  if (!before.length) return { ok: true, said: `no open request of ${limit} for ${holder} (already gone)` }
  const del = before[0].tile.getByTitle('Delete card request')
  if (!(await del.count())) return { ok: false, said: `the request "${before[0].text.slice(0, 80)}" has no delete for this web login (not its requester)` }
  await del.first().click()
  await page.locator('.ah-portal').filter({ visible: true }).filter({ hasText: /Delete Card/ }).last().locator('button').filter({ hasText: /^\s*(Delete|Deleting\.\.\.)\s*$/ }).click()
  await page.waitForTimeout(2_500)
  const said = (await toastsFor(page, 2_000)).join(' / ')
  const after = await find()
  return { ok: after.length < before.length, said: `${said || 'no message'}; "${before[0].text.slice(0, 70)}" ${after.length < before.length ? 'deleted' : 'still listed'}` }
}

/**
 * Card Register → Request New Card for the holder (the accountant's form): provider, currency, limit, justification,
 * NO BS control code (user rule: asked at activation). When the form refuses that, `soft` says what it showed and a
 * free kit BS code is filled. { ok, said, soft }.
 */
export async function requestCardFor(page, holder, limit, justification, currency = 'EUR') {
  await openHub(page, 'a', 'cards')
  await page.locator('button').filter({ hasText: /Request New Card/ }).first().click()
  const m = portalWith(page, 'Request New Card')
  await m.waitFor({ timeout: 15_000 })
  const who = await pickOption(page, field(m, 'Card Holder').getByRole('combobox').first(), holder)
  if (!new RegExp(esc(holder), 'i').test(who)) {
    await page.keyboard.press('Escape').catch(() => {})
    return { ok: false, said: `"${holder}" is not offered as Card Holder (picked "${who || 'nothing'}": a holder with a live card or request is blocked)`, soft: [] }
  }
  const provider = await pickOption(page, field(m, 'Card Provider').getByRole('combobox').first()).catch(() => '')
  await pickOption(page, field(m, 'Currency').getByRole('combobox').first(), currency).catch(() => '')
  await calc(field(m, 'Proposed Limit').locator('input').first(), limit)
  await m.locator('textarea').first().fill(justification)
  const submit = m.locator('button').filter({ hasText: /^\s*(Submit Request|Submitting\.\.\.|Submitting…)\s*$/ }).last()
  await closeOpenPicker(page, m, 'Request New Card')
  await press(submit)
  let said = await toastsFor(page, 3_000)
  const soft = []
  if (!(await m.waitFor({ state: 'hidden', timeout: 6_000 }).then(() => true, () => false))) {
    soft.push(`Request New Card without a BS control code was refused ("${said.join(' / ') || 'no message'}") — user rule: the BS code is asked at activation`)
    const bsInput = field(m, 'BS Control Code').locator('input').first()
    let code = ''
    for (const bs of KIT_BS_CODES) {
      if (!(await pickKitBs(page, bsInput, bs))) continue
      await closeOpenPicker(page, m, 'Request New Card')
      await press(submit)
      said = await toastsFor(page, 3_000)
      if (await m.waitFor({ state: 'hidden', timeout: 6_000 }).then(() => true, () => false)) {
        code = bs.code
        break
      }
      if (!/already assigned/i.test(said.join(' '))) break
      await bsInput.fill('').catch(() => {})
    }
    if (!code) return { ok: false, said: `${soft[0]}; with a kit BS code still refused ("${said.join(' / ') || 'no message'}")`, soft }
  }
  return { ok: true, said: `requested for ${who} (provider "${provider || 'none'}"): ${said.join(' / ') || 'saved'}`, soft }
}

// ── Settings: Request Cap, coordinator coding ───────────────────────────────────────────────────────

async function capSection(page) {
  await openHub(page, 'a', 'settings')
  await page.getByRole('heading', { name: 'Settings' }).first().waitFor({ timeout: 30_000 })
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

/** Settings → the card Request Cap as stored: { enabled, basis, max_amount, salary_multiplier }. */
export async function requestCapOf(page) {
  return readCap(await capSection(page))
}

/**
 * Sets the card Request Cap ({ enabled, basis: 'max_amount' | 'weekly_salary', max_amount, salary_multiplier }) and
 * saves. The inputs only take values while the cap is on, so it is switched on, filled, then switched off again when
 * `enabled` is false. A null salary_multiplier leaves the stored one (set to 1 only when it is 0, which blocks Save).
 */
export async function setRequestCap(page, wanted) {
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
  const after = await requestCapOf(page)
  return { before, after, said }
}

/** Settings → Approval & Override → "Require Coordinator Coding" on / off. { before, said }. */
export async function setCodingRequired(page, on) {
  await openHub(page, 'a', 'settings')
  await page.getByRole('heading', { name: 'Settings' }).first().waitFor({ timeout: 30_000 })
  const before = (await readSwitches(page))['Require Coordinator Coding']
  const said = await setSwitches(page, { 'Require Coordinator Coding': !!on })
  return { before, said }
}

async function coordSection(page) {
  await openHub(page, 'a', 'settings')
  await page.getByRole('heading', { name: 'Settings' }).first().waitFor({ timeout: 30_000 })
  const section = page.locator('div.rounded-xl').filter({ has: page.locator('h3').filter({ hasText: /coordinator/i }) }).first()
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

/** The open picker modal (department or users): selects exactly the wanted users ({ name, designation }), then Done. */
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
  await press(m.locator('button').filter({ hasText: /^\s*Done\s*$/ }).last())
  await m.waitFor({ state: 'hidden', timeout: 8_000 }).catch(() => {})
}

async function saveCoords(page, section) {
  const save = section.locator('button').filter({ hasText: /^\s*(Save|Saving\.\.\.)\s*$/ }).first()
  if (!(await save.count())) return 'nothing to save'
  await press(save)
  return (await toastsFor(page, 3_000)).join(' / ') || 'saved'
}

/**
 * Settings → Department Coordinator Designations: the department's row with these users and "Coding Required" on
 * (added when missing). { before: { existed, users, coding }, after, said } — `before` is what putCoordinatorsBack takes.
 */
export async function setCoordinators(page, dept, users, coding = true) {
  let section = await coordSection(page)
  let row = await coordRowOf(section, dept)
  const before = row ? { existed: true, ...(await readCoordRow(row)) } : { existed: false, users: [], coding: false }
  if (!row) {
    await section.locator('button').filter({ hasText: /add/i }).last().click()
    row = coordRows(section).last()
    await row.locator('button').first().click()
    await page.locator('.ah-portal').filter({ visible: true }).last().waitFor({ timeout: 10_000 }).catch(() => {})
    await page.locator('.ah-portal input').last().fill(dept).catch(() => {})
    await page.waitForTimeout(500)
    await page.locator('.ah-portal div.overflow-y-auto button').filter({ hasText: new RegExp(`^\\s*${esc(dept)}\\s*$`, 'i') }).first().click()
    await press(page.locator('.ah-portal button').filter({ hasText: /^\s*Done\s*$/ }).last())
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
  // The picker lists only the department's own users (SettingsPage.jsx coordPickerItems → USERS_BY_DEPT).
  const missing = users.filter((u) => !(after?.users || []).some((a) => a.name.toLowerCase() === String(u.name).toLowerCase())).map((u) => u.name)
  return { before, after, said, missing }
}

/** Puts the department's coordinator row back as setCoordinators found it (removed when it didn't exist). */
export async function putCoordinatorsBack(page, dept, before) {
  const section = await coordSection(page)
  const row = await coordRowOf(section, dept)
  if (!row) return before?.existed ? `${dept}'s coordinator row is gone — NOT put back` : 'already gone'
  if (!before?.existed) {
    await row.locator('button').filter({ hasText: /remove/i }).last().click()
    return `row removed: ${await saveCoords(page, section)}`
  }
  await row.locator('button').nth(1).click()
  await pickInModal(page, before.users || [])
  const sw = row.getByRole('switch').first()
  if (((await sw.getAttribute('aria-checked')) === 'true') !== !!before.coding) await sw.click()
  return `row put back: ${await saveCoords(page, section)}`
}

// ── Top-Up To Do ────────────────────────────────────────────────────────────────────────────────────

const amountRe = (n) => new RegExp(`(?<![\\d.])${Number(n).toFixed(2).replace('.', '\\.')}(?!\\d)`)

async function topUpCard(page, holder, amount) {
  await openHub(page, 'a', 'topups')
  await page.waitForTimeout(1_500)
  const buttons = page.locator('button').filter({ hasText: /^\s*Mark Topped Up\s*$/ })
  for (let i = 0; i < (await buttons.count()); i += 1) {
    const c = buttons.nth(i).locator(`xpath=ancestor::*[contains(normalize-space(.), "${holder}")][1]`)
    if (amountRe(amount).test(squash(await c.innerText().catch(() => '')))) return c
  }
  return null
}

/** Whether Top-Up To Do lists the holder's pending task of this amount. { listed, text }. */
export async function topUpTask(page, holder, amount) {
  const c = await topUpCard(page, holder, amount)
  return { listed: !!c, text: c ? squash(await c.innerText().catch(() => '')).slice(0, 240) : '' }
}

/**
 * Top-Up To Do → the holder's task of `amount` → Mark Topped Up: the over-limit alert (web kit CE-22) → Partial
 * Top-Up of `fits` with a note. { ok, alert, offNoNote, said }.
 */
export async function partialTopUp(page, holder, amount, fits, note) {
  let card = await topUpCard(page, holder, amount)
  if (!card) return { ok: false, alert: '', offNoNote: null, said: `${holder}'s ${Number(amount).toFixed(2)} task is not on Top-Up To Do` }
  await card.locator('button', { hasText: 'Mark Topped Up' }).click()
  const box = portalWith(page, 'Top-up would exceed the card limit')
  const alert = (await box.waitFor({ timeout: 8_000 }).then(() => true, () => false)) ? squash(await box.innerText()) : ''
  if (alert) await box.locator('button').filter({ hasText: /^\s*(Close|OK)\s*$/ }).first().click()
  else {
    const toasts = (await toastsFor(page, 2_000)).join(' / ')
    return { ok: false, alert: '', offNoNote: null, said: `Mark Topped Up gave no over-limit alert (${toasts || 'no message'}) — it may have topped up in full` }
  }
  card = await topUpCard(page, holder, amount)
  if (!card) return { ok: false, alert, offNoNote: null, said: 'the task left Top-Up To Do after the alert' }
  await card.locator('button', { hasText: 'Partial Top-Up' }).click()
  const m = portalWith(page, 'Submit Partial Top-Up')
  await m.waitFor({ timeout: 10_000 })
  const submit = m.locator('button').filter({ hasText: /^\s*(Submit Partial Top-Up|Submitting\.\.\.)\s*$/ })
  const offNoNote = await submit.isDisabled().catch(() => false)
  await calc(m.getByPlaceholder('0.00').first(), fits)
  await m.getByPlaceholder('Reason for partial top-up...').fill(note)
  await press(submit)
  await page.waitForTimeout(2_500)
  const said = (await toastsFor(page, 2_000)).join(' / ')
  return { ok: !(await m.isVisible().catch(() => false)), alert, offNoNote, said: said || 'submitted' }
}

// ── Web approval fallback (parent session, 24 Nov: "none blocked") ─────────────────────────────────────────────────────
// AEC-06 (app finding): the run's PENDING card request never reaches user2's Android Approval Queue. So the cases behind it
// aren't blocked, the web login approves / rejects the request instead, from Card Register → the card → Approve / Reject
// (the web kit's CE-04 / CE-45 steps). The web login joins card level 1 of user1's department beside user2 for that, and
// the SWEEP puts level 1 back to user2 ("levelsChanged").

/** The signed-in web login as { name, designation } (User Management). */
export async function webLoginPerson(page) {
  const { whoIsLoggedIn } = await import('../../../zillit_web/e2e/profiles.js')
  const { profileOf } = await import('./sa-artiste.mjs')
  const me = (await whoIsLoggedIn(page))?.fullName || ''
  const p = await profileOf(page, { name: me }).catch(() => ({}))
  return { name: me, designation: p.designation || '' }
}

/**
 * SEED's card levels, saved only when they changed since the kit's last save (parent session, 25 Nov ~01:20: an unchanged
 * SEED is skipped; ios-e2e's setCardLevels clears and re-saves the builder every time, so the SEED cache never applied).
 * `expectText` = the department row's text right after the kit's last save of these levels (kit state); while the row
 * still reads exactly that, nothing is saved. A changed row (another kit, or AEC-06/07's web-login level) is saved again.
 * { before, after, saved, picked? }; before = after when nothing was saved.
 */
export async function cardLevelsOnce(page, dept, users, expectText = '') {
  const { openApprovers, deptState, MODULES } = await import('../../../zillit_web/e2e/approvers/ap.js')
  const mod = MODULES.find((m) => m.id === 'card_expenses')
  await openApprovers(page, 'a', mod)
  const now = await deptState(page, dept).catch(() => null)
  if (expectText && now?.text && now.text === expectText) return { before: now, after: now, saved: 'already as wanted (nothing saved)' }
  const { setCardLevels } = await import('../../../ios-e2e/card-expenses/web-steps.js')
  const r = await setCardLevels(page, dept, users)
  await openApprovers(page, 'a', mod)
  const after = await deptState(page, dept).catch(() => null)
  return { ...r, after }
}

/** Card level 1 of `dept` = user2 and the web login. { before, picked, saved, web }. */
export async function webLoginOnLevel1(page, dept, user2) {
  const { setCardLevels } = await import('../../../ios-e2e/card-expenses/web-steps.js')
  const web = await webLoginPerson(page)
  const r = await setCardLevels(page, dept, [user2, web])
  return { ...r, web }
}

/**
 * Card Register → the holder's Pending card (of `limit`) → "Approve", or "Reject" → "Reject Card" with `reason`.
 * { ok, said, status }; ok = the card moved on (In-Progress / Approved, or Rejected).
 */
export async function decideCardRequest(page, holder, limit, decision, reason = '') {
  const reject = decision === 'reject'
  const pending = (await tiles(page, holder)).filter((c) => /Pending/i.test(c.status))
  const card = pending.find((c) => limitRe(limit).test(c.text)) || pending[0]
  if (!card) return { ok: false, said: `${holder} has no Pending card on Card Register`, status: '' }
  await openTile(page, card)
  const b = headerButton(page, reject ? 'Reject' : 'Approve')
  if (!(await b.isVisible().catch(() => false))) {
    return { ok: false, said: `no "${reject ? 'Reject' : 'Approve'}" for the web login on ${holder}'s pending card (not on its level?)`, status: '' }
  }
  await b.click()
  if (reject) {
    const m = portalWith(page, 'Reject Card')
    await m.waitFor({ timeout: 10_000 })
    await m.locator('textarea').first().fill(reason)
    await m.locator('button').filter({ hasText: /^\s*(Reject Card|Rejecting\.\.\.)\s*$/ }).first().click()
  }
  const said = await toastsFor(page, 3_000)
  await page.waitForTimeout(2_500)
  const now = squash(await page.locator('main').first().innerText().catch(() => '')).slice(0, 400)
  const status = (now.match(/\b(Rejected|In-Progress|Approved|Pending Approval|Pending \(\d+\/\d+\))/i) || [''])[0]
  return { ok: reject ? /Rejected/i.test(status) : /In-Progress|Approved/i.test(status), said: said.join(' / ') || 'no message', status }
}
