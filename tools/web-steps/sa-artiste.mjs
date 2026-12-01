// Web steps of the Android Supporting Artistes kit's precondition (tests/SupportingArtistesTest.java): the Extras Portal
// needs user1 (whoever is logged in on the phone) on the AD Register and booked on a submitted day, so they hold a
// voucher. Users aren't static (24 Nov: user1 is now a crew member of Camera), so the kit sets this up itself, as the web
// AD kit does for its user C (zillit_web/e2e/ad-dashboard: AD-03 register, AD-10 book, AD-43 call-in, AD-13 wrap, AD-15
// submit), with that kit's own helpers:
//
//   profileOf(page, who)        → { department, designation } as User Management shows them (read, nothing saved)
//   ensureArtiste(page, who)    → { registered, row, code, moved, said }: on the Register already, else registered through
//                                 "Add Direct Extra" → Crew member. The crew picker offers only Stand-Ins / Stunts /
//                                 Supporting Cast, so a user it doesn't offer is moved to Stand-Ins · Stand-in first (as the
//                                 web kit moves C; user, 21 Nov), and `moved` says what they were (the SWEEP puts it back)
//   ensureVoucherDay(page, who) → { ok, said }: today's day (the UTC date the AD Dashboard keys) submitted with `who` on it.
//                                 Books `who`, calls everyone in at one time, wraps everyone out, signs and submits. A day
//                                 already submitted without `who` can't take them: { ok: false } says so
//   restoreProfile(page, who, was) → what User Management said, putting the department / designation back
//
// Run through WebSteps with kit "supporting-artists" (an admin web login with AD Dashboard Posting).
import { changeProfile } from '../../../zillit_web/e2e/roles.js'
import { gotoApp } from '../../../zillit_web/e2e/ad-dashboard/fixtures.js'
import { btn, findArtiste, codeOf, openAD, popup, seen, setBooking, squash, toastsFor, today } from '../../../zillit_web/e2e/ad-dashboard/ad.js'
import { typeSignature } from '../../../zillit_web/e2e/ad-dashboard/ad-form.js'

const UM = '/film-tools/user-management'
const STAND_INS = { department: 'Stand-Ins', designation: 'Stand-in' }

/** User Management, searched for the user; their row (told from a namesake by the designation, when given). */
async function umRow(page, who) {
  await gotoApp(page, UM, 'a')
  const box = page.getByRole('searchbox', { name: 'Search' }).first()
  if (!(await box.waitFor({ timeout: 60_000 }).then(() => true, () => false))) {
    throw new Error(`User Management didn't open (an admin page): "${await seen(page, 200)}"`)
  }
  await page.waitForTimeout(2_000)
  await box.fill(who.name)
  await box.press('Enter')
  await page.waitForTimeout(2_500)
  const rows = page.getByRole('row').filter({ hasText: who.name })
  const n = await rows.count()
  for (let i = 0; i < n; i += 1) {
    const t = squash(await rows.nth(i).innerText()).toLowerCase()
    if (!who.designation || t.includes(String(who.designation).toLowerCase())) return rows.nth(i)
  }
  if (n) return rows.first()
  throw new Error(`User Management has no row "${who.name}"`)
}

/** The user's department and designation, read from User Management's "Change Profile" (closed, nothing saved). */
export async function profileOf(page, who) {
  const row = await umRow(page, who)
  await row.locator('#user_management_edit_button').first().click()
  const modal = page.locator(':is(.ant-modal,.zds-modal)').filter({ visible: true }).filter({ hasText: /Change Profile/ }).last()
  await modal.waitFor({ timeout: 15_000 })
  const selects = modal.locator(':is(.ant-select,.zds-select)')
  const department = squash(await selects.nth(0).innerText().catch(() => ''))
  const designation = squash(await selects.nth(1).innerText().catch(() => ''))
  await page.keyboard.press('Escape')
  await modal.waitFor({ state: 'hidden', timeout: 10_000 }).catch(() => {})
  return { department, designation }
}

/** Register → "Add Direct Extra" → Crew member → the crew picker: who is offered. { offered, picker, list }. */
async function crewPickerOffers(page, who) {
  await openAD(page, 'a', 'register')
  await btn(page, /^\s*Add Direct Extra\s*$/).click()
  await page.getByRole('heading', { name: 'New Direct Artiste' }).first().waitFor({ timeout: 30_000 })
  await btn(page, /^\s*Crew member\s*$/).click()
  const picker = page.getByRole('combobox').filter({ hasText: /Search crew…|No Supporting Cast, Stand-In or Stunts users/ }).first()
  const placeholder = squash(await picker.innerText().catch(() => ''))
  if (/No Supporting Cast/.test(placeholder)) return { offered: null, said: placeholder, list: [] }
  await picker.click()
  const list = page.getByRole('listbox').last()
  await list.waitFor({ timeout: 10_000 })
  await list.getByPlaceholder('Search…').fill(who.name).catch(() => {})
  await page.waitForTimeout(800)
  const option = list.getByRole('option').filter({ hasText: who.name }).first()
  if (await option.count()) return { offered: option, said: squash(await option.innerText()), list: [] }
  const offered = (await list.getByRole('option').allInnerTexts()).map(squash).slice(0, 8)
  await page.keyboard.press('Escape')
  return { offered: null, said: `offers ${offered.join(' · ') || 'nobody'}`, list: offered }
}

/** Registers `who` as a crew artiste (Direct PAYE, Stand-in, Non-union); the toast and the Register row. */
async function register(page, who) {
  const p = await crewPickerOffers(page, who)
  if (!p.offered) return { registered: false, said: `the crew picker doesn't offer ${who.name} (${p.said})` }
  await p.offered.click()
  const booking = await setBooking(page, { engagement: 'Direct PAYE', category: 'Stand-in', union: 'Non-union' })
  await btn(page, /^\s*Save & add to list\s*$/).click()
  const toast = (await toastsFor(page, 6_000)).join(' / ')
  const row = await findArtiste(page, who.name)
  return { registered: !!row, row, code: codeOf(row), said: `picked "${p.said}" · ${booking.join(', ')} · "${toast || 'no message'}"` }
}

/** `who` on the AD Register: found, else registered (moved to Stand-Ins first when the crew picker doesn't offer them). */
export async function ensureArtiste(page, who) {
  const row = await findArtiste(page, who.name)
  if (row) return { registered: true, row: row.slice(0, 200), code: codeOf(row), moved: null, said: 'already on the Register' }
  let r = await register(page, who)
  if (r.registered) return { ...r, row: r.row.slice(0, 200), moved: null }
  const was = await profileOf(page, who)
  const changed = await changeProfile(page, gotoApp, 'a', who, STAND_INS)
  const moved = { ...was, said: changed }
  r = await register(page, { ...who, designation: STAND_INS.designation })
  return { ...r, row: String(r.row || '').slice(0, 200), moved, said: `${was.department} · ${was.designation} → ${STAND_INS.department} · ${STAND_INS.designation} ("${changed}"); ${r.said}` }
}

/** Today's day reads submitted (Submit Day says "Day N submitted" or "Read only."). */
async function submittedNow(page) {
  await openAD(page, 'a', 'submit-day')
  const t = squash(await page.locator('body').innerText().catch(() => ''))
  return { submitted: /Day \d+ submitted|Read only\./.test(t), text: t }
}

/** `who`'s row on Today's List ('' when not on it). */
async function onTodaysList(page, who) {
  await openAD(page, 'a', 'todays-list')
  const row = page.locator('tbody tr').filter({ hasText: who.name }).first()
  return (await row.count()) ? squash(await row.innerText()) : ''
}

/**
 * Today's day (UTC) submitted with `who` on it, so the Extras Portal holds their voucher for it. Not submitted yet: books
 * `who` (Add Extra → Existing artiste), calls everyone in at 07:30 (Attendance → "Enter one time for all" → "Mark all
 * present"), wraps everyone out (Run Current Day → Wrap → "Mark all out"), signs (a typed signature, not saved) and
 * submits ("Submit Day & Post PO"). Returns { ok, said, day }.
 */
export async function ensureVoucherDay(page, who) {
  const day = today()
  const out = []
  let s = await submittedNow(page)
  let row = await onTodaysList(page, who)
  if (s.submitted) {
    return row
      ? { ok: true, day, said: `today (${day}) is submitted with ${who.name} on it: "${row.slice(0, 120)}"` }
      : { ok: false, day, said: `today (${day}, the UTC date the AD Dashboard keys) is already submitted without ${who.name}, and a submitted day takes nobody new — the voucher needs the next day (after 00:00 UTC)` }
  }
  if (!row) {
    await btn(page, /^\s*Add Extra\s*$/).click()
    const dlg = popup(page)
    await dlg.getByText('Add Extra', { exact: true }).first().waitFor({ timeout: 15_000 })
    await dlg.getByRole('combobox').filter({ hasText: /Search artistes…/ }).first().click()
    const list = page.getByRole('listbox').last()
    await list.waitFor({ timeout: 10_000 })
    await list.getByPlaceholder('Search…').fill(who.name).catch(() => {})
    await page.waitForTimeout(800)
    const option = list.getByRole('option').filter({ hasText: who.name }).first()
    if (!(await option.count())) {
      const offered = (await list.getByRole('option').allInnerTexts()).map(squash).slice(0, 8)
      await page.keyboard.press('Escape')
      return { ok: false, day, said: `"Existing artiste" doesn't offer ${who.name} (offers: ${offered.join(' · ') || 'nothing'})` }
    }
    await option.click()
    await dlg.locator('button').filter({ hasText: /Add to Today.s List/ }).first().click()
    out.push(`booked: "${(await toastsFor(page, 6_000)).join(' / ') || 'no message'}"`)
    await page.waitForTimeout(2_000)
    row = await onTodaysList(page, who)
    if (!row) return { ok: false, day, said: `${who.name} isn't on today's list after "Add to Today's List" (${out.join(' · ')})` }
  }
  // Call-in for everyone (AD-43).
  await openAD(page, 'a', 'attendance')
  const one = page.getByRole('button', { name: 'Enter one time for all' }).first()
  if (await one.count()) {
    await one.click()
    await page.getByLabel('Time').first().fill('07:30')
    await btn(page, /^\s*Mark all present\s*$/).click()
    out.push(`call-in: "${(await toastsFor(page, 5_000)).join(' / ') || 'no message'}"`)
  }
  // Wrap everyone out (AD-13).
  await openAD(page, 'a', 'live-day')
  await btn(page, /Meals done — Wrap/).click().catch(() => page.getByText('Wrap', { exact: true }).first().click().catch(() => {}))
  await page.waitForTimeout(1_000)
  const all = btn(page, /^\s*Mark all out\s*$/)
  if (await all.count()) {
    await all.click()
    out.push(`wrap: "${(await toastsFor(page, 4_000)).join(' / ') || 'no message'}"`)
  }
  // Sign and submit (AD-15).
  s = await submittedNow(page)
  const banner = (s.text.match(/(Not ready\.|Sign-off needed\.|Ready to submit\.)[^.]*\./) || [''])[0]
  if (/Not ready\./.test(banner)) return { ok: false, day, said: `Submit Day says "${banner}" (${out.join(' · ')})` }
  const { whoIsLoggedIn } = await import('../../../zillit_web/e2e/profiles.js')
  const me = (await whoIsLoggedIn(page).catch(() => null))?.fullName || 'e2e Android AD'
  await btn(page, /^\s*Add signature\s*$/).click()
  out.push(`signature: ${await typeSignature(page, me)}`)
  await page.waitForTimeout(1_000)
  const submit = page.getByRole('button', { name: /Submit Day & Post PO/ }).first()
  if (!(await submit.isEnabled().catch(() => false))) {
    const t = squash(await page.locator('body').innerText().catch(() => ''))
    return { ok: false, day, said: `"Submit Day & Post PO" is off after the signature ("${(t.match(/(Not ready\.|Sign-off needed\.|Ready to submit\.)[^.]*\./) || [''])[0]}"; ${out.join(' · ')})` }
  }
  await submit.click()
  const toast = (await toastsFor(page, 15_000)).join(' / ')
  await page.waitForTimeout(3_000)
  s = await submittedNow(page)
  out.push(`submit: "${toast || 'no message'}"`)
  return { ok: s.submitted, day, said: `${s.submitted ? 'submitted' : 'NOT submitted'} today (${day}) with ${who.name}: ${out.join(' · ')}` }
}

/** Puts `who`'s department / designation back to `was` (what ensureArtiste moved them from). */
export async function restoreProfile(page, who, was) {
  if (!was?.department || !was?.designation) return 'nothing recorded'
  const now = { ...who, designation: STAND_INS.designation }
  const said = await changeProfile(page, gotoApp, 'a', now, { department: was.department, designation: was.designation })
  return `${who.name} → ${was.department} · ${was.designation}: ${said}`
}
