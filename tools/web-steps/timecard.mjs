// Time Card web steps of the Android suites that the iOS kit's web-steps.js doesn't have. They wrap helpers the web
// Time Card kit exports (zillit_web/e2e/timecard/…), loaded with a DYNAMIC import inside each step: a helper file or
// export that isn't there yet fails only the step that needs it ("web step missing: …"), and every other Time Card web
// step keeps working. run.mjs loads ios-e2e/timecard/web-steps.js first, which points the web helpers at Account Hub
// Test. Each step takes the web page signed in as the accountant and the web kit's slot for gotoApp ('a').
//
// Agreed names (coordinator, 22 Nov; written by the main session):
//   publishProductionReport(page, slot, ymd, { call, wrap, name, approver }) → { created, approved, published, said, name }
//   (timecard/pr.js). The Android suites have one web login, so they pass no `approver` (decision, 22 Nov).

const WEB = '../../../zillit_web/e2e/'

/** The named export of a web-kit helper file, or a clear "web step missing" error. */
async function helper(rel, name) {
  let mod
  try {
    mod = await import(WEB + rel)
  } catch (e) {
    const msg = String(e?.message || e).split('\n')[0]
    if (e?.code === 'ERR_MODULE_NOT_FOUND' && msg.includes(rel.split('/').pop())) {
      throw new Error(`web step missing: ${name} (not exported yet by zillit_web/e2e/${rel})`)
    }
    throw new Error(`web step ${name}: zillit_web/e2e/${rel} didn't load: ${msg}`)
  }
  if (typeof mod[name] !== 'function') throw new Error(`web step missing: ${name} (not exported yet by zillit_web/e2e/${rel})`)
  return mod[name]
}

/**
 * A past production report for one day (YYYY-MM-DD) with only Call Time and Wrap Time, created, approved and
 * published on the web, so it fills the crew's time card for that day.
 */
export async function publishProductionReport(page, slot, ymd, times) {
  const fn = await helper('timecard/pr.js', 'publishProductionReport')
  const t = { ...(times || {}) }
  if (t.approver) return fn(page, slot, ymd, t)
  // The creator approves from Received only when the project's final approvers include them; in Account Hub Test the
  // Production Report approver is someone with no kit login, so the step never got a Received item (24 Nov, parent
  // session). As the web TC-40 does: the OTHER web login is the report's only approver besides the creator ({ only: true }),
  // signs from its own Received, and pr.js puts the project's approvers back after.
  const second = await openOtherLogin(page)
  if (!second.page) {
    const r = await fn(page, slot, ymd, t)
    r.said = `${r.said} · no second web login to approve (${second.why})`
    return r
  }
  try {
    const { whoIsLoggedIn } = await import(WEB + 'profiles.js')
    const { profileOf } = await import('./sa-artiste.mjs')
    const me = (await whoIsLoggedIn(page))?.fullName || ''
    const them = (await whoIsLoggedIn(second.page))?.fullName || ''
    const meP = await profileOf(page, { name: me }).catch(() => ({}))
    const themP = await profileOf(page, { name: them }).catch(() => ({}))
    t.approver = { page: second.page, slot: 'a', name: them, designation: themP.designation || '', department: themP.department || '', only: true }
    t.creator = { name: me, designation: meP.designation || '' }
    const r = await fn(page, slot, ymd, t)
    r.said = `${r.said} · approver: ${them} (${second.agent})`
    return r
  } finally {
    await second.context.close().catch(() => {})
  }
}

/** The other signed-in web login (qa-agents profiles beside the step's own), in Account Hub Test, or { why }. */
async function openOtherLogin(page) {
  const { readdirSync, statSync, existsSync } = await import('node:fs')
  const { join, dirname, basename } = await import('node:path')
  const mine = process.env.IOS_WEB_PROFILE || ''
  if (!mine) return { why: 'no web profile set' }
  // QA Agents profiles only (run.mjs sets ANDROID_QA_PROFILES_DIR): the step's own login may be the web kits' profile "a".
  const dir = process.env.ANDROID_QA_PROFILES_DIR || dirname(mine)
  const others = readdirSync(dir).filter((n) => !n.startsWith('.')).map((n) => join(dir, n))
    .filter((d) => d !== mine && statSync(d).isDirectory()).sort()
  const { openWeb } = await import('../../../ios-e2e/shared/web.js')
  const { target } = await import(WEB + 'env.js')
  const { whoIsLoggedIn } = await import(WEB + 'profiles.js')
  const { switchProject } = await import(WEB + 'deal-memo/project.js')
  const project = process.env.ZILLIT_PROJECT || 'Account Hub Test'
  const seen = []
  for (const prof of others) {
    const agent = basename(prof)
    if (existsSync(join(prof, 'SingletonLock'))) { seen.push(`${agent} busy`); continue }
    let opened
    try {
      opened = await openWeb(prof, agent)
    } catch (e) {
      seen.push(`${agent}: ${String(e?.message || e).split('\n')[0].slice(0, 80)}`)
      continue
    }
    const p2 = opened.page
    await p2.goto(new URL('/home', target.baseURL).href, { waitUntil: 'domcontentloaded' }).catch(() => {})
    await p2.waitForTimeout(3_000)
    const who = await whoIsLoggedIn(p2).catch(() => null)
    if (!who?.fullName) { seen.push(`${agent} signed out`); await opened.context.close().catch(() => {}); continue }
    // The other login must be another PERSON: with the web kits' Rudra login as the step's own, web-1 is Rudra too.
    const me = (await whoIsLoggedIn(page).catch(() => null))?.fullName || ''
    if (me && who.fullName === me) { seen.push(`${agent} is ${me} too`); await opened.context.close().catch(() => {}); continue }
    if (who.projectName !== project) await switchProject(p2, 'web', project).catch(() => {})
    return { page: p2, context: opened.context, agent }
  }
  return { why: seen.join('; ') || 'no other web profile' }
}

const sq = (s) => String(s || '').replace(/\s+/g, ' ').trim()

/**
 * The signed-in web user, as a second week owner, assigns their own week at `start` (UTC Monday ms) to `completer`
 * ({ name, designation }) with scope "This week" — the web kit's TC-20 steps (c1-completer.spec.js). Used by the Android
 * Review suite's ATC-61 when only two phones are connected (parent session, 24 Nov: "check whether a web agent profile can
 * play that third user"). { owner, assigned, said, panel }.
 */
export async function assignMyWeek(page, completer, start) {
  const { openWeek, btn, portalWith, toastsFor, openPanel } = await import(WEB + 'timecard/tc.js')
  const { whoIsLoggedIn } = await import(WEB + 'profiles.js')
  const owner = (await whoIsLoggedIn(page).catch(() => null))?.fullName || '?'
  await openWeek(page, 'a', start)
  await openPanel(page).catch(() => {})
  let panel = (sq(await page.locator('body').innerText()).match(/Time Card Assignment[\s\S]{0,200}/i) || [''])[0]
  if (panel.includes(completer.name)) return { owner, assigned: true, said: 'already assigned', panel: panel.slice(0, 200) }
  await btn(page, /^\s*Assign\s*$/).click()
  const m = portalWith(page, 'Assignment Settings')
  await m.waitFor({ timeout: 10_000 })
  const save = btn(m, /^\s*(Save Assignment|Saving…)\s*$/)
  await btn(m, /Select crew member/).click()
  const pick = portalWith(page, 'Select Crew Member')
  await pick.waitFor({ timeout: 10_000 })
  await pick.getByPlaceholder('Search crew members...').fill(completer.name)
  await page.waitForTimeout(800)
  const pickC = () => pick.locator('button').filter({ hasText: completer.name }).filter({ hasText: completer.designation || '' }).first()
  let user = pickC()
  if (!(await user.count())) {
    await btn(pick, /^\s*Other Users/).or(pick.getByText(/^\s*Other Users/)).first().click().catch(() => {})
    await page.waitForTimeout(800)
    user = pickC()
  }
  if (!(await user.count())) return { owner, assigned: false, said: `${completer.name} isn't offered in "Select Crew Member": "${sq(await pick.innerText()).slice(0, 200)}"`, panel: '' }
  await user.click()
  await btn(pick, /^\s*Submit\s*$/).click()
  await btn(m, /^\s*This week\s*$/).click().catch(() => {})
  await save.click()
  const said = (await toastsFor(page, 4_000)).join(' / ')
  await openWeek(page, 'a', start)
  await openPanel(page).catch(() => {})
  panel = (sq(await page.locator('body').innerText()).match(/Time Card Assignment[\s\S]{0,200}/i) || [''])[0]
  return { owner, assigned: panel.includes(completer.name), said: said || 'no message', panel: panel.slice(0, 200) }
}

/** The signed-in web user removes `completerName` from their week at `start` (TC-23's Unassign). { owner, removed, said }. */
export async function unassignMyWeek(page, completerName, start) {
  const { openWeek, btn, toastsFor, openPanel } = await import(WEB + 'timecard/tc.js')
  const { whoIsLoggedIn } = await import(WEB + 'profiles.js')
  const owner = (await whoIsLoggedIn(page).catch(() => null))?.fullName || '?'
  await openWeek(page, 'a', start)
  await openPanel(page).catch(() => {})
  const un = page.getByRole('button', { name: /Unassign/ }).or(btn(page, /^\s*Unassign\s*$/)).first()
  let said = 'no Unassign (nothing assigned)'
  if (await un.count()) {
    await un.click()
    const confirm = page.locator('.ah-portal').filter({ visible: true }).locator('button').filter({ hasText: /^\s*(Unassign|Remove|Confirm|Yes)\s*$/ }).first()
    if (await confirm.isVisible().catch(() => false)) await confirm.click()
    said = (await toastsFor(page, 4_000)).join(' / ') || 'removed'
    await page.waitForTimeout(1_500)
  }
  await openWeek(page, 'a', start)
  await openPanel(page).catch(() => {})
  const panel = (sq(await page.locator('body').innerText()).match(/Time Card Assignment[\s\S]{0,160}/i) || [''])[0]
  return { owner, removed: !panel.includes(completerName), said }
}
