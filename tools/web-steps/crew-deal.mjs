// Web steps of the Android Time Card / Payroll precondition "the week owner (user1, whoever is logged in on the phone)
// has an Active deal that starts before the kit's weeks" — the web Time Card kit's ensureBDeal
// (zillit_web/e2e/timecard/deal.js) with the crew member passed in, and the crew part (complete details, sign, send for
// approval) left to the phone (tests/CrewDeal.java). Built from the web Deal Memo kit's dm.js helpers, which point the
// web helpers at Account Hub Test. Run through WebSteps with kit "deal-memo".
//
//   dealOf(page, who)              → the crew member's live deal { ref, status, period, start } or null
//   deleteDeal(page, ref)          → { ref, gone }
//   issueDeal(page, who, from, to) → { ref, filled } or { refused, filled }: Non-Union UK setup, dates from → to
//   approveEverywhere(page, who)   → the step's own login, then every other web login whose Approval Queue lists the deal, signs it
import { readdirSync, statSync } from 'node:fs'
import { basename, dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import {
  allRows, confirmDialog, crewPicker, dealRows, dealsSearch, editSection, fillForIssue, hasTab, leaveBuilder, openModule,
  refusalShown, signDocument, squash, startDeal, statusWord,
} from '../../../zillit_web/e2e/deal-memo/dm.js'
import { periodStart } from '../../../zillit_web/e2e/timecard/deal.js'
import { gotoApp } from '../../../zillit_web/e2e/deal-memo/fixtures.js'
import { setGoto } from '../../../zillit_web/e2e/ah-shared.js'
import { ensureToolViewing } from '../../../ios-e2e/shared/web-admin.js'

const LIVE = /^(Draft|Issued|Awaiting Approval|Approved|Active)$/

/**
 * The crew member's Deal Memo Viewing (the Permission grid). The shared rights helpers navigate through ah-shared's go(),
 * which a kit has to point at its own gotoApp first (23 Nov: "goto is not a function" — the Deal Memo kit's dm.js
 * doesn't), so it's pointed at the Deal Memo kit's here. Returns { before, after }.
 */
export async function ensureDealMemoViewing(page, who) {
  setGoto(gotoApp)
  // `tools`: the phone's live-tool check looks for these (not the calling kit's own tool).
  return { ...(await ensureToolViewing(page, who, ['Deal Memo', 'Deal Memos'])), tools: ['Deal Memo', 'Deal Memos'] }
}
const blocked = (what) => {
  throw new Error(what)
}
const esc = (s) => String(s).replace(/[.*+?^${}()|[\]\\]/g, '\\$&')

/** The crew member's rows on All Deals (their name; their designation / department when the list has a namesake). */
async function rowsOf(page, who) {
  await openModule(page, 'a', '/deals')
  await dealsSearch(page).fill(who.name)
  await page.waitForTimeout(1_500)
  const mine = (await allRows(page)).filter((r) => String(r.crew || '').includes(who.name))
  const role = squash(`${who.department || ''} ${who.designation || ''}`).toLowerCase()
  if (mine.length > 1 && role) {
    const narrowed = mine.filter((r) => squash(r.dept).toLowerCase().includes(squash(who.designation || '').toLowerCase()))
    if (narrowed.length) return narrowed
  }
  return mine
}

/** The crew member's live deal (Draft / Issued / Awaiting Approval / Approved / Active), or null. */
export async function dealOf(page, who) {
  const row = (await rowsOf(page, who)).find((r) => LIVE.test(statusWord(r.status)))
  return row ? { ref: row.ref || null, status: statusWord(row.status), period: row.period || '', start: periodStart(row.period) } : null
}

/** All Deals → the deal's delete → the confirm. */
export async function deleteDeal(page, ref) {
  await openModule(page, 'a', '/deals')
  await dealsSearch(page).fill(ref)
  await page.waitForTimeout(1_500)
  await dealRows(page).filter({ hasText: ref }).first().getByRole('button', { name: 'delete' }).click()
  await confirmDialog(page, /^(Delete|Yes|Confirm)/i)
  await page.waitForTimeout(3_000)
  await dealsSearch(page).fill(ref)
  await page.waitForTimeout(1_500)
  return { ref, gone: !(await dealRows(page).filter({ hasText: ref }).count()) }
}

/** Create → Non-Union (the Deal Memo kit's UK setup) → the crew member → dates from → to → what Issue needs → Issue Memo. */
export async function issueDeal(page, who, from, to) {
  await openModule(page, 'a', '/deals')
  await startDeal(page, 'Non-Union')
  const picker = await crewPicker(page)
  if (!(await picker.count())) blocked('the deal builder has no crew picker under Crew Details → Edit')
  await picker.click()
  const list = page.getByRole('listbox').last()
  await list.waitFor({ timeout: 10_000 })
  const search = list.getByPlaceholder('Search…')
  if (await search.count()) await search.fill(who.name)
  await page.waitForTimeout(800)
  let options = list.getByRole('option').filter({ hasText: who.name })
  for (const part of [who.designation, who.department].filter(Boolean)) {
    const narrowed = options.filter({ hasText: new RegExp(esc(part), 'i') })
    if ((await options.count()) > 1 && (await narrowed.count())) options = narrowed
  }
  if (!(await options.count())) {
    const offered = (await list.getByRole('option').allInnerTexts()).map(squash).slice(0, 8)
    await page.keyboard.press('Escape')
    await leaveBuilder(page).catch(() => {})
    return { refused: `${who.name} isn't offered in the crew picker (offered: ${offered.join(' · ') || 'nothing'}); a crew member held by another live deal isn't offered`, filled: [] }
  }
  const picked = squash(await options.first().innerText())
  await options.first().click()
  await page.waitForTimeout(2_000)
  await editSection(page, 'Deal Structure')
  const card = page.getByText('Dates & Duration', { exact: true }).first().locator('xpath=ancestor::*[.//input[@type="date"]][1]')
  for (const [i, v] of [[0, from], [1, to]]) {
    const input = card.locator('input[type="date"]').nth(i)
    if (!(await input.isVisible().catch(() => false))) continue
    await input.fill(v)
    await input.press('Tab')
  }
  const dates = await Promise.all([0, 1].map((i) => card.locator('input[type="date"]').nth(i).inputValue().catch(() => '?')))
  const filled = [`crew "${picked}"`, `dates ${dates.join(' → ')}`, ...(await fillForIssue(page))]
  await page.getByRole('button', { name: 'Issue Memo' }).first().click()
  await page.waitForTimeout(2_500)
  if (!(await page.getByRole('button', { name: 'Back to deal' }).isVisible().catch(() => false))) {
    const refused = await refusalShown(page)
    await leaveBuilder(page)
    return { refused: `${refused || 'no preview and no message'} (filled: ${filled.join(', ')})`, filled }
  }
  await page.getByRole('button', { name: 'Issue Memo' }).last().click()
  // A confirmation some builds ask before issuing (24 Nov: the deal stayed a Draft with no reference shown): answered.
  await page.waitForTimeout(1_500)
  const confirm = page.getByRole('button', { name: /^(Issue|Issue Memo|Issue memo|Confirm|Yes|Yes, issue)$/ }).filter({ visible: true })
  if ((await confirm.count()) && !(await page.getByRole('button', { name: 'Back to deal' }).isVisible().catch(() => false))) {
    await confirm.last().click().catch(() => {})
  }
  const later = page.getByRole('button', { name: 'Later' })
  if (await later.waitFor({ timeout: 6_000 }).then(() => true, () => false)) await later.click()
  await page.waitForURL(/\/deals\/[^/]+$/, { timeout: 60_000 }).catch(() => {})
  await page.waitForTimeout(4_000)
  const text = squash(await page.locator('main').first().innerText().catch(() => ''))
  return { ref: (text.match(/\b((?:DM|DRFT)-[\w-]+)\b/) || [])[1] || '?', filled, page: text.slice(0, 400) }
}

/** On an open web login in the project: its Approval Queue's deal of `who` → "Approve & Sign". { who, did }. */
async function approveOn(page, who) {
  const { target } = await import('../../../zillit_web/e2e/env.js')
  const { whoIsLoggedIn } = await import('../../../zillit_web/e2e/profiles.js')
  const { switchProject } = await import('../../../zillit_web/e2e/deal-memo/project.js')
  const project = process.env.ZILLIT_PROJECT || 'Account Hub Test'
  await page.goto(new URL('/home', target.baseURL).href, { waitUntil: 'domcontentloaded' })
  await page.waitForTimeout(3_000)
  const now = (await whoIsLoggedIn(page).catch(() => null))
  if (now?.projectName !== project || /\/projects\/?$/.test(new URL(page.url()).pathname)) await switchProject(page, 'web', project)
  const me = (await whoIsLoggedIn(page).catch(() => null))?.fullName || ''
  if (!me) return { who: '', did: 'signed out (no user on /home)' }
  await openModule(page, 'a', '/approval-queue')
  if (!(await hasTab(page, 'Approval Queue'))) return { who: me, did: 'no Approval Queue (not a Deal Memo approver)' }
  await page.waitForTimeout(2_000)
  const item = page.locator('div[role="button"]').filter({ hasText: who.name }).first()
  if (!(await item.count())) return { who: me, did: `the queue doesn't list ${who.name}'s deal` }
  await item.click()
  await page.waitForTimeout(4_000)
  const approve = page.getByRole('button', { name: /Approve & Sign/ }).first()
  if (!(await approve.isVisible().catch(() => false))) return { who: me, did: 'listed, but no "Approve & Sign" (already signed at this level?)' }
  const toast = await signDocument(page, blocked, 'Approve & Sign', async () => {}, me, { approver: true })
  await page.waitForTimeout(3_000)
  return { who: me, did: `approved and signed ("${squash(toast).slice(0, 80)}")` }
}

/**
 * Every signed-in web login whose Deal Memo Approval Queue lists the crew member's deal opens it and "Approve & Sign"s
 * it: the step's OWN login first when it is given a page (the warm web-step server's login, e.g. the web kits' Rudra
 * login "a", Level 1 — parent session, 25 Nov ~01:45: SEED2 approved nothing while web-1 was iOS's), then the other
 * QA Agents profiles (qa-agents/data/profiles/*). A profile that is open elsewhere is reported busy (the caller runs
 * rounds). approveEverywhere(page, who) or, page-less, approveEverywhere(who). Returns [{ agent, who, did }].
 */
export async function approveEverywhere(pageOrWho, maybeWho) {
  const given = typeof pageOrWho?.goto === 'function' ? pageOrWho : null
  const who = given ? maybeWho : pageOrWho
  const { openWeb } = await import('../../../ios-e2e/shared/web.js')
  const { readFileSync, writeFileSync, mkdirSync } = await import('node:fs')
  const chosen = process.env.IOS_WEB_PROFILE || ''
  const chosenAgent = process.env.IOS_WEB_AGENT || ''
  // A login found not to be a Deal Memo approver, or signed out, is skipped for an hour instead of being relaunched every
  // round (parent session, 25 Nov ~01:48: round 1 spent ~60 s relaunching web-2 / web-3).
  const cacheDir = fileURLToPath(new URL('../../build/web-steps/', import.meta.url))
  const cacheFile = (agent) => join(cacheDir, `.approver-${String(agent).replace(/[^\w-]/g, '_')}.json`)
  const cachedNo = (agent) => {
    try {
      const c = JSON.parse(readFileSync(cacheFile(agent), 'utf8'))
      return Date.now() - c.at < 60 * 60_000 ? c : null
    } catch {
      return null
    }
  }
  const remember = (agent, r) => {
    if (!/no Approval Queue|signed out|couldn't open|nobody is signed in/i.test(String(r.did || ''))) return
    try {
      mkdirSync(cacheDir, { recursive: true })
      writeFileSync(cacheFile(agent), JSON.stringify({ who: r.who || '', did: r.did, at: Date.now() }))
    } catch {}
  }
  const out = []
  let ownWho = ''
  if (given) {
    const agent = chosenAgent || basename(chosen) || 'this login'
    try {
      const r = await approveOn(given, who)
      ownWho = r.who
      out.push({ agent, ...r })
    } catch (e) {
      out.push({ agent, did: `failed: ${String(e?.message || e).split('\n')[0]}` })
    }
  }
  // QA Agents profiles only (run.mjs sets ANDROID_QA_PROFILES_DIR): the warm login may be the web kits' profile "a",
  // whose neighbours were never approved for this suite.
  const dir = process.env.ANDROID_QA_PROFILES_DIR || (chosen ? dirname(chosen) : '')
  const profiles = dir ? readdirSync(dir).filter((n) => !n.startsWith('.')).map((n) => join(dir, n)).filter((d) => d !== chosen && statSync(d).isDirectory()).sort() : []
  const { readlinkSync } = await import('node:fs')
  const liveLock = (d) => {
    try {
      const pid = Number(String(readlinkSync(join(d, 'SingletonLock'))).split('-').pop())
      if (!pid) return false
      process.kill(pid, 0)
      return true
    } catch {
      return false
    }
  }
  for (const prof of profiles) {
    const agent = basename(prof)
    const no = cachedNo(agent)
    if (no) {
      out.push({ agent, who: no.who, did: `${no.did} (known this hour; not opened)` })
      continue
    }
    // A profile another run has open is skipped at once (openWeb would wait up to 10 min on it; 25 Nov).
    if (liveLock(prof)) {
      out.push({ agent, did: 'busy' })
      continue
    }
    process.env.IOS_WEB_PROFILE = prof
    process.env.IOS_WEB_AGENT = agent
    let opened
    try {
      opened = await openWeb()
    } catch (e) {
      const r = { agent, did: /open in another browser|SingletonLock|ProcessSingleton|already in use/i.test(String(e?.message)) ? 'busy' : `couldn't open: ${String(e?.message).split('\n')[0]}` }
      remember(agent, r)
      out.push(r)
      continue
    }
    const { context, page } = opened
    try {
      const r = await approveOn(page, who)
      remember(agent, r)
      // The same person as the step's own login has nothing more to sign at their level.
      out.push({ agent, ...r, ...(ownWho && r.who === ownWho && !/approved and signed/.test(r.did) ? { did: `${r.did} (same person as the step's login)` } : {}) })
    } catch (e) {
      out.push({ agent, did: `failed: ${String(e?.message || e).split('\n')[0]}` })
    } finally {
      await context.close().catch(() => {})
    }
  }
  process.env.IOS_WEB_PROFILE = chosen
  process.env.IOS_WEB_AGENT = chosenAgent
  return out
}

/**
 * Ends a crew member's Active deal the way the web kit's DM-66 does (user, 24 Nov via the parent session: "Yes, turn them
 * on"): Notices → the deal's row → Send → last pay day = yesterday (UTC) → Send Notice. The server's daily
 * autoDeactivateExpiredDeals job then deactivates it, which frees the crew member for a new deal. { ok, said, row }.
 */
export async function sendNoticeFor(page, who, ref) {
  const { modal } = await import('../../../zillit_web/e2e/deal-memo/dm.js')
  await openModule(page, 'a', '/notices')
  await page.getByRole('textbox', { name: /^Search notices/ }).fill(who.name).catch(() => {})
  await page.waitForTimeout(1_500)
  const row = page.locator('table tbody tr').filter({ hasText: ref }).first()
  if (!(await row.count())) return { ok: false, said: `${ref} is not on Notices`, row: '' }
  const before = squash(await row.innerText())
  if (/Notice Sent by/i.test(before)) return { ok: true, said: 'a notice was already sent', row: before.slice(0, 200) }
  const send = row.getByRole('button', { name: 'Send', exact: true })
  if (!(await send.count())) return { ok: false, said: `no Send on ${ref}'s row`, row: before.slice(0, 200) }
  await send.click()
  const dlg = modal(page)
  await dlg.waitFor({ timeout: 10_000 })
  const day = dlg.locator('input[type="date"]').first()
  const body = dlg.locator('textarea').first()
  const payDay = new Date(Date.now() - 86_400_000).toISOString().slice(0, 10)
  await day.fill(payDay)
  await body.fill(`${await body.inputValue()}\n\ne2e Android notice (Time Card deal ${ref})`)
  await dlg.getByRole('button', { name: 'Send Notice' }).click()
  await dlg.waitFor({ state: 'hidden', timeout: 20_000 }).catch(() => {})
  await page.waitForTimeout(3_000)
  const after = squash(await row.innerText().catch(() => ''))
  return { ok: /Notice Sent by/i.test(after), said: `last pay day ${payDay}`, row: after.slice(0, 200) }
}

/**
 * A short deal for the signed-in web user as crew (user, 25 Nov via the parent session: Rudra gets a ~3-week deal for
 * Crew DOOD ACD-10 / ACD-15): as admin, issue a Non-Union deal to themself from `from` to `to`; then as the crew member,
 * Complete your details, sign every chip, Send for Approval (the web Time Card kit's issueToB / bSignsAndSends). The
 * approvals are separate (approveEverywhere for the web levels, the phone for Aseries Mobiles). { ref, who, said[] }.
 */
export async function issueOwnShortDeal(page, from, to) {
  const { whoIsLoggedIn } = await import('../../../zillit_web/e2e/profiles.js')
  const { signEveryChip, modal } = await import('../../../zillit_web/e2e/deal-memo/dm.js')
  const { fillCrewDetails } = await import('../../../zillit_web/e2e/deal-memo/lifecycle-helpers.js')
  const me = (await whoIsLoggedIn(page))?.fullName || ''
  if (!me) throw new Error('nobody is signed in on this web profile')
  const said = []
  const live = await dealOf(page, { name: me })
  if (live) return { ref: live.ref, who: me, said: [`${me} already holds ${live.ref} (${live.status}, ${live.period}); nothing issued`] }
  const r = await issueDeal(page, { name: me }, from, to)
  if (r.refused) throw new Error(`issuing ${me} a deal was refused: ${r.refused}`)
  said.push(`issued ${r.ref} to ${me}, ${from} → ${to}`)
  const noShot = async () => {}
  await openModule(page, 'a', '/my-deal')
  await page.waitForTimeout(4_000)
  const complete = page.getByRole('button', { name: /Complete your details/ }).first()
  if (await complete.isVisible().catch(() => false)) {
    await complete.click()
    await page.waitForURL(/\/my-deal\/complete$/, { timeout: 30_000 }).catch(() => {})
    await page.waitForTimeout(4_000)
    const d = await fillCrewDetails(page, noShot, 'own-deal-details')
    said.push(`details: ${d.filled.length} filled, Save & Finish ${d.canFinish ? 'pressed' : 'NOT available'}, ${d.left} still missing`)
    await openModule(page, 'a', '/my-deal')
    await page.waitForTimeout(4_000)
  }
  const signed = await signEveryChip(page, blocked, noShot, me, { firstWait: 15_000 })
  said.push(`signed: ${signed.join(' · ') || 'nothing asked'}`)
  await openModule(page, 'a', '/my-deal')
  await page.waitForTimeout(4_000)
  const send = page.getByRole('button', { name: 'Send for Approval' }).first()
  if (await send.isVisible().catch(() => false)) {
    await send.click()
    await page.waitForTimeout(4_000)
    const dlg = modal(page)
    if (await dlg.isVisible().catch(() => false)) throw new Error(`Send for Approval was refused: "${squash(await dlg.innerText()).slice(0, 300)}" (${said.join(' · ')})`)
    said.push('sent for approval')
  } else said.push(`no Send for Approval on My Deal ("${squash(await page.locator('main').first().innerText().catch(() => '')).slice(0, 160)}")`)
  const now = await dealOf(page, { name: me })
  return { ref: now?.ref || r.ref, status: now?.status || '?', who: me, said }
}

/**
 * Ends a deal the way the web kit does: Notices → the deal's row → "Deactivate" when offered (DM-68: only in the
 * Deactivated group and only while no last pay date is set), else the DM-66 notice (last pay day yesterday, which the
 * daily job deactivates). { ok, how, said, row }.
 */
export async function endDeal(page, who, ref) {
  const { modal } = await import('../../../zillit_web/e2e/deal-memo/dm.js')
  await openModule(page, 'a', '/notices')
  await page.getByRole('textbox', { name: /^Search notices/ }).fill(who.name).catch(() => {})
  await page.waitForTimeout(1_500)
  const row = page.locator('table tbody tr').filter({ hasText: ref }).first()
  if (!(await row.count())) return { ok: false, how: '', said: `${ref} is not on Notices`, row: '' }
  const deact = row.getByRole('button', { name: 'Deactivate', exact: true })
  if (await deact.count()) {
    await deact.click()
    const dlg = modal(page)
    await dlg.waitFor({ timeout: 10_000 })
    const date = dlg.locator('input[type="date"]').first()
    if (!(await date.inputValue().catch(() => ''))) await date.fill(new Date(Date.now() + 86_400_000).toISOString().slice(0, 10))
    await dlg.getByRole('button', { name: 'Deactivate', exact: true }).click()
    await page.waitForTimeout(4_000)
    const now = await dealOf(page, who)
    return { ok: !now || now.ref !== ref || /Deactivat/i.test(now.status), how: 'Deactivate', said: now ? `${now.ref} ${now.status}` : 'no live deal left', row: '' }
  }
  const n = await sendNoticeFor(page, who, ref)
  return { ...n, how: 'notice (Deactivate not offered: a deal shows it only in the Deactivated group with no last pay date)' }
}
